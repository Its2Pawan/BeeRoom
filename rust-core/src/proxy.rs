//! Proxy profiles: parsing, validation, redaction, latency test.
//! Chromium performs the actual proxying (see docs/ARCHITECTURE.md §6);
//! this module owns the profile model and never logs passwords.

use std::fmt;
use std::net::{TcpStream, ToSocketAddrs};
use std::time::{Duration, Instant};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ProxyScheme {
    Http,
    Https,
    Socks4,
    Socks5,
}

impl ProxyScheme {
    pub fn parse(s: &str) -> Result<Self, ProxyError> {
        match s.to_ascii_lowercase().as_str() {
            "http" => Ok(Self::Http),
            "https" => Ok(Self::Https),
            "socks4" => Ok(Self::Socks4),
            "socks5" => Ok(Self::Socks5),
            other => Err(ProxyError::UnsupportedScheme(other.to_string())),
        }
    }
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Http => "http",
            Self::Https => "https",
            Self::Socks4 => "socks4",
            Self::Socks5 => "socks5",
        }
    }
    /// Value for Chromium's `--proxy-server` flag.
    pub fn chromium_flag(&self, host: &str, port: u16) -> String {
        format!("{}://{}:{}", self.as_str(), host, port)
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ProxyError {
    UnsupportedScheme(String),
    MissingHost,
    BadPort(String),
    BadUrl(String),
}

impl fmt::Display for ProxyError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::UnsupportedScheme(s) => write!(f, "unsupported proxy scheme: {s}"),
            Self::MissingHost => write!(f, "proxy host is empty"),
            Self::BadPort(p) => write!(f, "bad proxy port: {p}"),
            Self::BadUrl(u) => write!(f, "bad proxy url: {u}"),
        }
    }
}
impl std::error::Error for ProxyError {}

#[derive(Clone, PartialEq, Eq)]
pub struct ProxyProfile {
    pub name: String,
    pub scheme: ProxyScheme,
    pub host: String,
    pub port: u16,
    pub username: Option<String>,
    /// Stored via Android Keystore on device; held here only in memory.
    pub password: Option<String>,
    pub enabled: bool,
    pub is_default: bool,
    pub last_latency_ms: Option<u64>,
    /// Optional PAC (proxy auto-config) URL; when set it wins over host/port.
    pub pac_url: Option<String>,
    /// Host patterns that bypass this proxy (`*.local`, `localhost`, ...).
    pub bypass_list: Vec<String>,
    pub test_history: Vec<ProxyTestResult>,
}

/// One proxy connectivity test outcome (latency history entry).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ProxyTestResult {
    pub tested_at: i64,
    pub ok: bool,
    pub latency_ms: Option<u64>,
    pub error: Option<String>,
}

impl ProxyTestResult {
    pub fn success(tested_at: i64, latency_ms: u64) -> Self {
        Self { tested_at, ok: true, latency_ms: Some(latency_ms), error: None }
    }
    pub fn failure(tested_at: i64, error: &str) -> Self {
        Self { tested_at, ok: false, latency_ms: None, error: Some(error.to_string()) }
    }
}

/// Debug is hand-written so passwords can never leak into logs.
impl fmt::Debug for ProxyProfile {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ProxyProfile")
            .field("name", &self.name)
            .field("scheme", &self.scheme)
            .field("host", &self.host)
            .field("port", &self.port)
            .field("username", &self.username)
            .field("password", &self.password.as_ref().map(|_| "***"))
            .field("enabled", &self.enabled)
            .finish()
    }
}

impl ProxyProfile {
    /// Parse `scheme://[user[:pass]@]host:port`.
    pub fn parse_url(name: &str, url: &str) -> Result<Self, ProxyError> {
        let (scheme_s, rest) = url
            .split_once("://")
            .ok_or_else(|| ProxyError::BadUrl(url.to_string()))?;
        let scheme = ProxyScheme::parse(scheme_s)?;
        let (auth, hostport) = match rest.rsplit_once('@') {
            Some((a, h)) => (Some(a), h),
            None => (None, rest),
        };
        let (username, password) = match auth {
            Some(a) => match a.split_once(':') {
                Some((u, p)) => (Some(u.to_string()), Some(p.to_string())),
                None => (Some(a.to_string()), None),
            },
            None => (None, None),
        };
        let (host, port_s) = hostport
            .rsplit_once(':')
            .ok_or_else(|| ProxyError::BadUrl(url.to_string()))?;
        if host.is_empty() {
            return Err(ProxyError::MissingHost);
        }
        let port: u16 = port_s
            .trim_end_matches('/')
            .parse()
            .map_err(|_| ProxyError::BadPort(port_s.to_string()))?;
        if port == 0 {
            return Err(ProxyError::BadPort(port_s.to_string()));
        }
        Ok(Self {
            name: name.to_string(),
            scheme,
            host: host.to_string(),
            port,
            username,
            password,
            enabled: true,
            is_default: false,
            last_latency_ms: None,
            pac_url: None,
            bypass_list: Vec::new(),
            test_history: Vec::new(),
        })
    }

    pub fn redacted_url(&self) -> String {
        match (&self.username, &self.password) {
            (Some(u), Some(_)) => format!(
                "{}://{}:***@{}:{}",
                self.scheme.as_str(),
                u,
                self.host,
                self.port
            ),
            (Some(u), None) => {
                format!("{}://{}@{}:{}", self.scheme.as_str(), u, self.host, self.port)
            }
            _ => format!("{}://{}:{}", self.scheme.as_str(), self.host, self.port),
        }
    }

    pub fn chromium_proxy_server(&self) -> String {
        self.scheme.chromium_flag(&self.host, self.port)
    }

    /// TCP connect latency test. Does not authenticate, sends no password.
    pub fn test_latency(&mut self, timeout: Duration) -> Result<u64, String> {
        let addr = format!("{}:{}", self.host, self.port)
            .to_socket_addrs()
            .map_err(|e| format!("resolve: {e}"))?
            .next()
            .ok_or("resolve: no address")?;
        let start = Instant::now();
        TcpStream::connect_timeout(&addr, timeout).map_err(|e| format!("connect: {e}"))?;
        let ms = start.elapsed().as_millis() as u64;
        self.last_latency_ms = Some(ms);
        Ok(ms)
    }
}

/// Import a list, one proxy URL per line; `#` comments and blanks skipped.
/// Returns (parsed, errors with line numbers) — never silently drops.
pub fn import_list(text: &str) -> (Vec<ProxyProfile>, Vec<(usize, String)>) {
    let mut ok = Vec::new();
    let mut errs = Vec::new();
    for (i, line) in text.lines().enumerate() {
        let line = line.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        match ProxyProfile::parse_url(&format!("imported-{}", i + 1), line) {
            Ok(p) => ok.push(p),
            Err(e) => errs.push((i + 1, e.to_string())),
        }
    }
    (ok, errs)
}

/// Validate a PAC URL: http(s), a host, and a `.pac` path (query allowed).
pub fn validate_pac_url(url: &str) -> Result<(), ProxyError> {
    let (scheme, rest) = url
        .split_once("://")
        .ok_or_else(|| ProxyError::BadUrl(url.to_string()))?;
    if !matches!(scheme.to_ascii_lowercase().as_str(), "http" | "https") {
        return Err(ProxyError::UnsupportedScheme(scheme.to_string()));
    }
    let (authority, path) = match rest.find('/') {
        Some(i) => (&rest[..i], &rest[i..]),
        None => (rest, ""),
    };
    if authority.is_empty() || authority.contains(char::is_whitespace) {
        return Err(ProxyError::MissingHost);
    }
    let path_only = path.split(['?', '#']).next().unwrap_or("");
    if !path_only.to_ascii_lowercase().ends_with(".pac") {
        return Err(ProxyError::BadUrl(format!("PAC url must end in .pac: {url}")));
    }
    Ok(())
}

/// Host-pattern match: `*` all, `*.example.com` subdomains + apex,
/// otherwise exact (case-insensitive).
pub fn host_matches_pattern(host: &str, pattern: &str) -> bool {
    let host = host.to_ascii_lowercase();
    let pattern = pattern.trim().to_ascii_lowercase();
    if pattern == "*" {
        return true;
    }
    if let Some(suffix) = pattern.strip_prefix("*.") {
        return host == suffix || host.ends_with(&format!(".{suffix}"));
    }
    host == pattern
}

impl ProxyProfile {
    pub fn set_pac_url(&mut self, url: Option<&str>) -> Result<(), ProxyError> {
        match url {
            Some(u) => {
                validate_pac_url(u)?;
                self.pac_url = Some(u.to_string());
            }
            None => self.pac_url = None,
        }
        Ok(())
    }

    /// Chromium flag for PAC mode (`--proxy-pac-url=...`), if configured.
    pub fn chromium_pac_flag(&self) -> Option<String> {
        self.pac_url.as_ref().map(|u| format!("--proxy-pac-url={u}"))
    }

    pub fn bypasses(&self, host: &str) -> bool {
        self.bypass_list.iter().any(|p| host_matches_pattern(host, p))
    }

    /// Record a test outcome; keeps the last 50, updates last_latency_ms.
    pub fn record_test(&mut self, result: ProxyTestResult) {
        if result.ok {
            self.last_latency_ms = result.latency_ms;
        }
        self.test_history.push(result);
        if self.test_history.len() > 50 {
            let excess = self.test_history.len() - 50;
            self.test_history.drain(..excess);
        }
    }

    pub fn avg_latency_ms(&self) -> Option<f64> {
        let samples: Vec<u64> = self
            .test_history
            .iter()
            .filter_map(|r| r.latency_ms)
            .collect();
        (!samples.is_empty())
            .then(|| samples.iter().sum::<u64>() as f64 / samples.len() as f64)
    }

    pub fn best_latency_ms(&self) -> Option<u64> {
        self.test_history.iter().filter_map(|r| r.latency_ms).min()
    }

    /// Fraction of tests that succeeded (0.0..=1.0), None if untested.
    pub fn success_rate(&self) -> Option<f64> {
        (!self.test_history.is_empty()).then(|| {
            self.test_history.iter().filter(|r| r.ok).count() as f64
                / self.test_history.len() as f64
        })
    }

    /// Full URL; password included only when explicitly requested
    /// (export-for-backup flow). Default exports are redacted.
    pub fn export_url(&self, include_password: bool) -> String {
        match (&self.username, &self.password) {
            (Some(u), Some(p)) if include_password => {
                format!("{}://{}:{}@{}:{}", self.scheme.as_str(), u, p, self.host, self.port)
            }
            _ => self.redacted_url(),
        }
    }
}

/// Per-host assignment: traffic to `pattern` uses profile `profile_name`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ProxyAssignment {
    pub pattern: String,
    pub profile_name: String,
}

/// Profile collection: CRUD, default handling, import/export (txt/json),
/// and per-host assignment resolution.
#[derive(Debug, Clone, Default)]
pub struct ProxyManager {
    profiles: Vec<ProxyProfile>,
    assignments: Vec<ProxyAssignment>,
}

impl ProxyManager {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn list(&self) -> &[ProxyProfile] {
        &self.profiles
    }

    pub fn get(&self, name: &str) -> Option<&ProxyProfile> {
        self.profiles.iter().find(|p| p.name == name)
    }

    pub fn get_mut(&mut self, name: &str) -> Option<&mut ProxyProfile> {
        self.profiles.iter_mut().find(|p| p.name == name)
    }

    /// Add a profile; names must be unique. First profile becomes default.
    pub fn add(&mut self, mut profile: ProxyProfile) -> Result<(), String> {
        if profile.name.trim().is_empty() {
            return Err("proxy profile name is empty".into());
        }
        if self.get(&profile.name).is_some() {
            return Err(format!("proxy profile already exists: {}", profile.name));
        }
        if self.profiles.is_empty() {
            profile.is_default = true;
        } else if profile.is_default {
            for p in &mut self.profiles {
                p.is_default = false;
            }
        }
        self.profiles.push(profile);
        Ok(())
    }

    /// Add or replace by name (import flows).
    pub fn upsert(&mut self, profile: ProxyProfile) {
        match self.profiles.iter().position(|p| p.name == profile.name) {
            Some(pos) => self.profiles[pos] = profile,
            None => {
                let _ = self.add(profile);
            }
        }
    }

    pub fn remove(&mut self, name: &str) -> bool {
        let Some(pos) = self.profiles.iter().position(|p| p.name == name) else {
            return false;
        };
        let was_default = self.profiles[pos].is_default;
        self.profiles.remove(pos);
        self.assignments.retain(|a| a.profile_name != name);
        if was_default {
            if let Some(first) = self.profiles.first_mut() {
                first.is_default = true;
            }
        }
        true
    }

    pub fn rename(&mut self, old: &str, new: &str) -> Result<(), String> {
        if self.get(new).is_some() {
            return Err(format!("proxy profile already exists: {new}"));
        }
        match self.get_mut(old) {
            Some(p) => {
                p.name = new.to_string();
                for a in &mut self.assignments {
                    if a.profile_name == old {
                        a.profile_name = new.to_string();
                    }
                }
                Ok(())
            }
            None => Err(format!("no such proxy profile: {old}")),
        }
    }

    pub fn set_enabled(&mut self, name: &str, enabled: bool) -> bool {
        match self.get_mut(name) {
            Some(p) => {
                p.enabled = enabled;
                true
            }
            None => false,
        }
    }

    pub fn set_default(&mut self, name: &str) -> bool {
        if self.get(name).is_none() {
            return false;
        }
        for p in &mut self.profiles {
            p.is_default = p.name == name;
            if p.is_default {
                p.enabled = true;
            }
        }
        true
    }

    pub fn default_profile(&self) -> Option<&ProxyProfile> {
        self.profiles
            .iter()
            .find(|p| p.is_default && p.enabled)
            .or_else(|| self.profiles.iter().find(|p| p.enabled))
    }

    // ---- assignments ----

    pub fn assign(&mut self, pattern: &str, profile_name: &str) -> Result<(), String> {
        if self.get(profile_name).is_none() {
            return Err(format!("no such proxy profile: {profile_name}"));
        }
        self.assignments.retain(|a| a.pattern != pattern);
        self.assignments.push(ProxyAssignment {
            pattern: pattern.to_string(),
            profile_name: profile_name.to_string(),
        });
        Ok(())
    }

    pub fn unassign(&mut self, pattern: &str) -> bool {
        let before = self.assignments.len();
        self.assignments.retain(|a| a.pattern != pattern);
        self.assignments.len() != before
    }

    pub fn assignments(&self) -> &[ProxyAssignment] {
        &self.assignments
    }

    /// Resolve the profile for a host: explicit assignment (longest
    /// pattern wins) -> default. Disabled profiles and bypassed hosts
    /// resolve to None (direct connection).
    pub fn profile_for_host(&self, host: &str) -> Option<&ProxyProfile> {
        let mut best: Option<&ProxyAssignment> = None;
        for a in &self.assignments {
            if host_matches_pattern(host, &a.pattern)
                && best.map(|b| a.pattern.len() > b.pattern.len()).unwrap_or(true)
            {
                best = Some(a);
            }
        }
        let profile = match best {
            Some(a) => self.get(&a.profile_name),
            None => self.default_profile(),
        }?;
        if !profile.enabled || profile.bypasses(host) {
            None
        } else {
            Some(profile)
        }
    }

    // ---- import / export ----

    /// One URL per line. Passwords only with `include_passwords`.
    pub fn export_txt(&self, include_passwords: bool) -> String {
        self.profiles
            .iter()
            .map(|p| format!("# {}\n{}", p.name, p.export_url(include_passwords)))
            .collect::<Vec<_>>()
            .join("\n")
    }

    pub fn import_txt(&mut self, text: &str) -> (usize, Vec<(usize, String)>) {
        let (parsed, errors) = import_list(text);
        let mut added = 0;
        for profile in parsed {
            // De-duplicate imported names instead of failing the batch.
            let mut profile = profile;
            if self.get(&profile.name).is_some() {
                let mut n = 2;
                while self.get(&format!("{}-{n}", profile.name)).is_some() {
                    n += 1;
                }
                profile.name = format!("{}-{n}", profile.name);
            }
            if self.add(profile).is_ok() {
                added += 1;
            }
        }
        (added, errors)
    }

    pub fn export_json(&self, include_passwords: bool) -> String {
        let items: Vec<String> = self
            .profiles
            .iter()
            .map(|p| {
                format!(
                    "{{\"name\":\"{}\",\"scheme\":\"{}\",\"host\":\"{}\",\"port\":{},\
                     \"username\":{},\"password\":{},\"enabled\":{},\"is_default\":{},\
                     \"pac_url\":{}}}",
                    crate::json_escape(&p.name),
                    p.scheme.as_str(),
                    crate::json_escape(&p.host),
                    p.port,
                    p.username
                        .as_ref()
                        .map(|u| format!("\"{}\"", crate::json_escape(u)))
                        .unwrap_or_else(|| "null".into()),
                    match (&p.password, include_passwords) {
                        (Some(pw), true) => format!("\"{}\"", crate::json_escape(pw)),
                        _ => "null".into(),
                    },
                    p.enabled,
                    p.is_default,
                    p.pac_url
                        .as_ref()
                        .map(|u| format!("\"{}\"", crate::json_escape(u)))
                        .unwrap_or_else(|| "null".into()),
                )
            })
            .collect();
        format!("[{}]", items.join(","))
    }

    /// Import the JSON produced by `export_json`.
    /// Returns (added, errors).
    pub fn import_json(&mut self, json: &str) -> (usize, Vec<String>) {
        fn str_field(obj: &str, name: &str) -> Option<String> {
            let pat = format!("\"{name}\"");
            let start = obj.find(&pat)? + pat.len();
            let rest = obj[start..].trim_start().strip_prefix(':')?.trim_start();
            let rest = rest.strip_prefix('"')?;
            let mut out = String::new();
            let mut chars = rest.chars();
            while let Some(c) = chars.next() {
                match c {
                    '"' => return Some(out),
                    '\\' => match chars.next() {
                        Some(other) => out.push(other),
                        None => break,
                    },
                    c => out.push(c),
                }
            }
            None
        }
        fn num_field(obj: &str, name: &str) -> Option<u64> {
            let pat = format!("\"{name}\"");
            let start = obj.find(&pat)? + pat.len();
            let rest = obj[start..].trim_start().strip_prefix(':')?.trim_start();
            rest.chars()
                .take_while(|c| c.is_ascii_digit())
                .collect::<String>()
                .parse()
                .ok()
        }
        let mut added = 0;
        let mut errors = Vec::new();
        for obj in json.split("},{") {
            let (Some(name), Some(scheme), Some(host), Some(port)) = (
                str_field(obj, "name"),
                str_field(obj, "scheme"),
                str_field(obj, "host"),
                num_field(obj, "port"),
            ) else {
                if obj.contains("\"name\"") {
                    errors.push(format!("bad proxy object: {}", &obj[..obj.len().min(60)]));
                }
                continue;
            };
            let auth = match (str_field(obj, "username"), str_field(obj, "password")) {
                (Some(u), Some(p)) => format!("{u}:{p}@"),
                (Some(u), None) => format!("{u}@"),
                _ => String::new(),
            };
            match ProxyProfile::parse_url(&name, &format!("{scheme}://{auth}{host}:{port}")) {
                Ok(mut profile) => {
                    profile.enabled = !obj.contains("\"enabled\":false");
                    if let Some(pac) = str_field(obj, "pac_url") {
                        let _ = profile.set_pac_url(Some(&pac));
                    }
                    self.upsert(profile);
                    added += 1;
                }
                Err(e) => errors.push(format!("{name}: {e}")),
            }
        }
        (added, errors)
    }
}
