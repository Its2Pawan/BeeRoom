//! Session restore: snapshot serialize/parse, recently-closed tabs,
//! crash-recovery flag.
//!
//! On-disk format is line-based with backslash escaping so it can be
//! written atomically (write temp + rename) by the Android layer and
//! diffed by humans:
//! ```text
//! beeroom-session v1
//! saved_at=1700000000
//! clean_shutdown=1
//! active=0
//! tab<TAB>url<TAB>title<TAB>group<TAB>pinned
//! closed<TAB>url<TAB>title<TAB>closed_at
//! ```
//! Private tabs are never written (same rule as tabs::snapshot).

use crate::tabs::TabManager;

pub const SESSION_FORMAT_VERSION: u32 = 1;
pub const MAX_RECENTLY_CLOSED: usize = 25;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SessionTab {
    pub url: String,
    pub title: String,
    pub group: Option<String>,
    pub pinned: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ClosedTab {
    pub url: String,
    pub title: String,
    pub closed_at: i64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SessionSnapshot {
    pub version: u32,
    pub saved_at: i64,
    /// False means the previous run died (crash/kill) -> offer restore.
    pub clean_shutdown: bool,
    pub active_index: Option<usize>,
    pub tabs: Vec<SessionTab>,
    pub recently_closed: Vec<ClosedTab>,
}

impl Default for SessionSnapshot {
    fn default() -> Self {
        Self {
            version: SESSION_FORMAT_VERSION,
            saved_at: 0,
            clean_shutdown: true,
            active_index: None,
            tabs: Vec::new(),
            recently_closed: Vec::new(),
        }
    }
}

fn esc(s: &str) -> String {
    s.replace('\\', "\\\\")
        .replace('\t', "\\t")
        .replace('\n', "\\n")
        .replace('\r', "\\r")
}

fn unesc(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut chars = s.chars();
    while let Some(c) = chars.next() {
        if c == '\\' {
            match chars.next() {
                Some('t') => out.push('\t'),
                Some('n') => out.push('\n'),
                Some('r') => out.push('\r'),
                Some(other) => out.push(other),
                None => out.push('\\'),
            }
        } else {
            out.push(c);
        }
    }
    out
}

impl SessionSnapshot {
    /// Snapshot the non-private tabs of a TabManager.
    pub fn from_tab_manager(tabs: &TabManager, saved_at: i64, clean_shutdown: bool) -> Self {
        let mut session_tabs = Vec::new();
        let mut active_index = None;
        for tab in tabs.tabs().iter().filter(|t| !t.private) {
            if tabs.active() == Some(tab.id) {
                active_index = Some(session_tabs.len());
            }
            session_tabs.push(SessionTab {
                url: tab.url.clone(),
                title: tab.title.clone(),
                group: tab.group.clone(),
                pinned: tab.pinned,
            });
        }
        Self {
            version: SESSION_FORMAT_VERSION,
            saved_at,
            clean_shutdown,
            active_index,
            tabs: session_tabs,
            recently_closed: tabs
                .closed_tabs()
                .iter()
                .map(|t| ClosedTab {
                    url: t.url.clone(),
                    title: t.title.clone(),
                    closed_at: saved_at,
                })
                .collect(),
        }
    }

    pub fn serialize(&self) -> String {
        let mut out = format!(
            "beeroom-session v{}\nsaved_at={}\nclean_shutdown={}\nactive={}\n",
            self.version,
            self.saved_at,
            u8::from(self.clean_shutdown),
            self.active_index.map(|i| i.to_string()).unwrap_or_else(|| "-1".into())
        );
        for tab in &self.tabs {
            out.push_str(&format!(
                "tab\t{}\t{}\t{}\t{}\n",
                esc(&tab.url),
                esc(&tab.title),
                esc(tab.group.as_deref().unwrap_or("")),
                u8::from(tab.pinned)
            ));
        }
        for closed in &self.recently_closed {
            out.push_str(&format!(
                "closed\t{}\t{}\t{}\n",
                esc(&closed.url),
                esc(&closed.title),
                closed.closed_at
            ));
        }
        out
    }

    pub fn parse(text: &str) -> Result<Self, String> {
        let mut lines = text.lines();
        let header = lines.next().ok_or("session: empty")?;
        let version: u32 = header
            .strip_prefix("beeroom-session v")
            .and_then(|v| v.trim().parse().ok())
            .ok_or_else(|| format!("session: bad header: {header}"))?;
        if version > SESSION_FORMAT_VERSION {
            return Err(format!("session: unsupported version {version}"));
        }
        let mut snap = SessionSnapshot { version, ..Default::default() };
        for line in lines {
            if line.is_empty() {
                continue;
            }
            if let Some(v) = line.strip_prefix("saved_at=") {
                snap.saved_at = v.parse().map_err(|_| "session: bad saved_at")?;
            } else if let Some(v) = line.strip_prefix("clean_shutdown=") {
                snap.clean_shutdown = v == "1" || v.eq_ignore_ascii_case("true");
            } else if let Some(v) = line.strip_prefix("active=") {
                let idx: i64 = v.parse().map_err(|_| "session: bad active")?;
                snap.active_index = usize::try_from(idx).ok();
            } else if let Some(rest) = line.strip_prefix("tab\t") {
                let parts: Vec<&str> = rest.split('\t').collect();
                if parts.len() != 4 {
                    return Err(format!("session: bad tab line: {line}"));
                }
                snap.tabs.push(SessionTab {
                    url: unesc(parts[0]),
                    title: unesc(parts[1]),
                    group: {
                        let g = unesc(parts[2]);
                        if g.is_empty() { None } else { Some(g) }
                    },
                    pinned: parts[3] == "1",
                });
            } else if let Some(rest) = line.strip_prefix("closed\t") {
                let parts: Vec<&str> = rest.split('\t').collect();
                if parts.len() != 3 {
                    return Err(format!("session: bad closed line: {line}"));
                }
                snap.recently_closed.push(ClosedTab {
                    url: unesc(parts[0]),
                    title: unesc(parts[1]),
                    closed_at: parts[2].parse().unwrap_or(0),
                });
            } else {
                return Err(format!("session: unknown line: {line}"));
            }
        }
        if let Some(idx) = snap.active_index {
            if idx >= snap.tabs.len() {
                snap.active_index = snap.tabs.len().checked_sub(1);
            }
        }
        Ok(snap)
    }

    /// Restore tabs into a manager. Returns tabs opened.
    pub fn restore_into(&self, tabs: &mut TabManager) -> usize {
        let mut opened_ids = Vec::new();
        for tab in &self.tabs {
            let id = tabs.open(&tab.url, false);
            if let Some(group) = &tab.group {
                tabs.set_group(id, Some(group));
            }
            tabs.set_title(id, &tab.title);
            tabs.set_pinned(id, tab.pinned);
            opened_ids.push(id);
        }
        if let Some(idx) = self.active_index {
            if let Some(id) = opened_ids.get(idx) {
                tabs.set_active(*id);
            }
        }
        opened_ids.len()
    }

    /// Offer "restore session?" when the last run crashed and there is
    /// something worth restoring.
    pub fn should_offer_restore(&self) -> bool {
        !self.clean_shutdown && !self.tabs.is_empty()
    }

    /// Mark a fresh snapshot as crashed (written at startup with
    /// clean_shutdown=0, flipped to 1 on graceful exit).
    pub fn mark_running(&mut self) {
        self.clean_shutdown = false;
    }

    pub fn mark_clean_shutdown(&mut self) {
        self.clean_shutdown = true;
    }
}

/// Bounded LIFO stack of recently closed tabs (Ctrl+Shift+T).
#[derive(Debug, Clone, Default)]
pub struct RecentlyClosed {
    items: Vec<ClosedTab>,
    pub capacity: usize,
}

impl RecentlyClosed {
    pub fn new() -> Self {
        Self { items: Vec::new(), capacity: MAX_RECENTLY_CLOSED }
    }

    pub fn push(&mut self, url: &str, title: &str, closed_at: i64) {
        self.items.push(ClosedTab {
            url: url.to_string(),
            title: title.to_string(),
            closed_at,
        });
        if self.capacity > 0 && self.items.len() > self.capacity {
            let excess = self.items.len() - self.capacity;
            self.items.drain(..excess);
        }
    }

    pub fn pop(&mut self) -> Option<ClosedTab> {
        self.items.pop()
    }

    /// Most-recent first, for the menu UI.
    pub fn list(&self) -> Vec<&ClosedTab> {
        self.items.iter().rev().collect()
    }

    pub fn len(&self) -> usize {
        self.items.len()
    }

    pub fn is_empty(&self) -> bool {
        self.items.is_empty()
    }

    pub fn clear(&mut self) {
        self.items.clear();
    }
}
