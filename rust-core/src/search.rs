//! Omnibox classification + search-engine URL building.
//! Pure functions: the UI asks here whether typed text is a URL to
//! navigate to or a query to send to the configured search engine.

use crate::tabs::url_encode;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OmniboxKind {
    /// Fully-qualified or host-like input: navigate directly.
    Url,
    /// Internal page (`about:home`, `beeroom://settings`, ...).
    Internal,
    /// Free text: send to the search engine.
    Search,
}

fn is_ipv4(host: &str) -> bool {
    let parts: Vec<&str> = host.split('.').collect();
    parts.len() == 4
        && parts
            .iter()
            .all(|p| !p.is_empty() && p.len() <= 3 && p.chars().all(|c| c.is_ascii_digit())
                && p.parse::<u16>().map(|n| n <= 255).unwrap_or(false))
}

fn host_part(s: &str) -> &str {
    let end = s.find(['/', '?', '#']).unwrap_or(s.len());
    let hostport = &s[..end];
    // Strip :port (but keep IPv6 literals intact enough for classification).
    if hostport.starts_with('[') {
        return hostport;
    }
    match hostport.rsplit_once(':') {
        Some((h, p)) if !p.is_empty() && p.chars().all(|c| c.is_ascii_digit()) => h,
        _ => hostport,
    }
}

fn looks_like_host(s: &str) -> bool {
    if s.contains(char::is_whitespace) || s.starts_with('.') || s.starts_with('-') {
        return false;
    }
    let host = host_part(s);
    if host == "localhost" || is_ipv4(host) {
        return true;
    }
    if host.starts_with('[') && host.contains(']') {
        return true; // IPv6 literal
    }
    // domain.tld : labels of [a-z0-9-], final label alphabetic, len >= 2
    let labels: Vec<&str> = host.split('.').collect();
    labels.len() >= 2
        && labels.iter().all(|l| {
            !l.is_empty()
                && l.len() <= 63
                && l.chars().all(|c| c.is_ascii_alphanumeric() || c == '-')
                && !l.starts_with('-')
                && !l.ends_with('-')
        })
        && labels
            .last()
            .map(|t| t.len() >= 2 && t.chars().all(|c| c.is_ascii_alphabetic()))
            .unwrap_or(false)
}

/// Classify omnibox input.
pub fn classify(input: &str) -> OmniboxKind {
    let s = input.trim();
    if s.is_empty() {
        return OmniboxKind::Search;
    }
    let lower = s.to_ascii_lowercase();
    if lower.starts_with("about:") || lower.starts_with("beeroom://") || lower.starts_with("chrome://") {
        return OmniboxKind::Internal;
    }
    if lower.starts_with("http://") || lower.starts_with("https://") || lower.starts_with("file://") {
        return OmniboxKind::Url;
    }
    if looks_like_host(s) {
        return OmniboxKind::Url;
    }
    OmniboxKind::Search
}

/// Build a search URL from a template containing `{query}`.
/// A template without the placeholder gets the query appended.
pub fn build_search_url(template: &str, query: &str) -> String {
    let encoded = url_encode(query.trim());
    if template.contains("{query}") {
        template.replace("{query}", &encoded)
    } else {
        format!("{template}{encoded}")
    }
}

/// Resolve omnibox input to a navigable URL using a search template.
pub fn resolve(input: &str, search_template: &str) -> String {
    let s = input.trim();
    match classify(s) {
        OmniboxKind::Internal => s.to_string(),
        OmniboxKind::Url => {
            let lower = s.to_ascii_lowercase();
            if lower.contains("://") {
                s.to_string()
            } else if host_part(s) == "localhost" || is_ipv4(host_part(s)) {
                format!("http://{s}") // local dev servers rarely have TLS
            } else {
                format!("https://{s}")
            }
        }
        OmniboxKind::Search => build_search_url(search_template, s),
    }
}

/// A search engine definition (built-in or user-added).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SearchEngine {
    pub name: String,
    /// Omnibox keyword, e.g. `g` for Google (`g rust` searches Google).
    pub keyword: String,
    /// URL template containing `{query}`.
    pub template: String,
}

impl SearchEngine {
    pub fn new(name: &str, keyword: &str, template: &str) -> Result<Self, String> {
        let engine = Self {
            name: name.trim().to_string(),
            keyword: keyword.trim().to_ascii_lowercase(),
            template: template.trim().to_string(),
        };
        engine.validate()?;
        Ok(engine)
    }

    pub fn validate(&self) -> Result<(), String> {
        if self.name.is_empty() {
            return Err("search engine: name is empty".into());
        }
        if self.keyword.is_empty() || self.keyword.contains(char::is_whitespace) {
            return Err("search engine: keyword must be one word".into());
        }
        if !self.template.contains("{query}") {
            return Err("search engine: template must contain {query}".into());
        }
        if !(self.template.starts_with("https://") || self.template.starts_with("http://")) {
            return Err("search engine: template must be http(s)".into());
        }
        Ok(())
    }

    pub fn search_url(&self, query: &str) -> String {
        build_search_url(&self.template, query)
    }
}

/// Engines shipped with BeeRoom. DuckDuckGo is the default (settings).
/// Order is deliberate: privacy/independent engines first (DuckDuckGo,
/// Brave Search, Mojeek, SearXNG), then Google/Bing as optional choices
/// for users who want them — user's mood, user's choice.
/// SearXNG here points at a public instance as a starting point; users
/// can set their own instance (Settings::set_searxng_instance).
pub fn builtin_search_engines() -> Vec<SearchEngine> {
    [
        ("duckduckgo", "ddg", "https://duckduckgo.com/?q={query}"),
        ("brave", "br", "https://search.brave.com/search?q={query}"),
        ("mojeek", "m", "https://www.mojeek.com/search?q={query}"),
        ("searxng", "sx", "https://searx.be/search?q={query}"),
        ("google", "g", "https://www.google.com/search?q={query}"),
        ("bing", "b", "https://www.bing.com/search?q={query}"),
        ("startpage", "sp", "https://www.startpage.com/sp/search?query={query}"),
        ("wikipedia", "w", "https://en.wikipedia.org/w/index.php?search={query}"),
        ("youtube", "yt", "https://www.youtube.com/results?search_query={query}"),
        ("github", "gh", "https://github.com/search?q={query}"),
    ]
    .iter()
    .map(|(n, k, t)| SearchEngine {
        name: n.to_string(),
        keyword: k.to_string(),
        template: t.to_string(),
    })
    .collect()
}

pub fn builtin_search_engine(name_or_keyword: &str) -> Option<SearchEngine> {
    let needle = name_or_keyword.trim().to_ascii_lowercase();
    builtin_search_engines()
        .into_iter()
        .find(|e| e.name == needle || e.keyword == needle)
}

/// If input starts with an engine keyword (`g rust lifetimes`), return
/// (engine, remaining query). Lets the omnibox honour per-engine keywords.
pub fn keyword_search<'a>(input: &str, engines: &'a [SearchEngine]) -> Option<(&'a SearchEngine, String)> {
    let (first, rest) = input.trim().split_once(char::is_whitespace)?;
    let engine = engines.iter().find(|e| e.keyword == first.to_ascii_lowercase())?;
    let query = rest.trim();
    if query.is_empty() {
        None
    } else {
        Some((engine, query.to_string()))
    }
}
