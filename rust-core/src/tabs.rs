//! Tab model: open/close/restore, groups, private tabs, session snapshot.

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Tab {
    pub id: u64,
    pub url: String,
    pub title: String,
    pub group: Option<String>,
    pub private: bool,
    pub pinned: bool,
}

#[derive(Debug, Default)]
pub struct TabManager {
    tabs: Vec<Tab>,
    closed: Vec<Tab>,
    active: Option<u64>,
    next_id: u64,
}

impl TabManager {
    pub fn new() -> Self {
        Self { next_id: 1, ..Default::default() }
    }

    pub fn open(&mut self, url: &str, private: bool) -> u64 {
        let id = self.next_id;
        self.next_id += 1;
        self.tabs.push(Tab {
            id,
            url: url.to_string(),
            title: String::new(),
            group: None,
            private,
            pinned: false,
        });
        self.active = Some(id);
        id
    }

    pub fn close(&mut self, id: u64) -> bool {
        if let Some(pos) = self.tabs.iter().position(|t| t.id == id) {
            let tab = self.tabs.remove(pos);
            if !tab.private {
                self.closed.push(tab); // private tabs are never restorable
            }
            if self.active == Some(id) {
                self.active = self.tabs.last().map(|t| t.id);
            }
            true
        } else {
            false
        }
    }

    pub fn restore_closed(&mut self) -> Option<u64> {
        let tab = self.closed.pop()?;
        let id = tab.id;
        self.tabs.push(tab);
        self.active = Some(id);
        Some(id)
    }

    pub fn set_group(&mut self, id: u64, group: Option<&str>) -> bool {
        match self.tabs.iter_mut().find(|t| t.id == id) {
            Some(t) => {
                t.group = group.map(str::to_string);
                true
            }
            None => false,
        }
    }

    pub fn tabs(&self) -> &[Tab] {
        &self.tabs
    }
    pub fn active(&self) -> Option<u64> {
        self.active
    }

    /// Session snapshot: one `id<TAB>private<TAB>group<TAB>url` per line.
    /// Private tabs are excluded by design.
    pub fn snapshot(&self) -> String {
        self.tabs
            .iter()
            .filter(|t| !t.private)
            .map(|t| {
                format!(
                    "{}\t0\t{}\t{}",
                    t.id,
                    t.group.as_deref().unwrap_or(""),
                    t.url
                )
            })
            .collect::<Vec<_>>()
            .join("\n")
    }

    pub fn restore_snapshot(&mut self, text: &str) -> usize {
        let mut n = 0;
        for line in text.lines() {
            let parts: Vec<&str> = line.splitn(4, '\t').collect();
            if parts.len() == 4 {
                let id = self.open(parts[3], false);
                if !parts[2].is_empty() {
                    self.set_group(id, Some(parts[2]));
                }
                n += 1;
            }
        }
        n
    }
}

/// Decide whether omnibox input is a URL or a search query.
pub fn omnibox_target(input: &str, search_template: &str) -> String {
    let s = input.trim();
    let looks_like_host = !s.contains(' ')
        && (s.contains('.') || s.starts_with("localhost"))
        && !s.starts_with('.');
    if s.starts_with("http://") || s.starts_with("https://") || s.starts_with("about:") {
        s.to_string()
    } else if looks_like_host {
        format!("https://{s}")
    } else {
        search_template.replace("{query}", &url_encode(s))
    }
}

pub fn url_encode(s: &str) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(b as char)
            }
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

impl TabManager {
    /// Recently closed (non-private) tabs, oldest first.
    pub fn closed_tabs(&self) -> &[Tab] {
        &self.closed
    }

    pub fn set_title(&mut self, id: u64, title: &str) -> bool {
        match self.tabs.iter_mut().find(|t| t.id == id) {
            Some(t) => {
                t.title = title.to_string();
                true
            }
            None => false,
        }
    }

    pub fn set_pinned(&mut self, id: u64, pinned: bool) -> bool {
        match self.tabs.iter_mut().find(|t| t.id == id) {
            Some(t) => {
                t.pinned = pinned;
                true
            }
            None => false,
        }
    }

    pub fn set_active(&mut self, id: u64) -> bool {
        if self.tabs.iter().any(|t| t.id == id) {
            self.active = Some(id);
            true
        } else {
            false
        }
    }

    pub fn get(&self, id: u64) -> Option<&Tab> {
        self.tabs.iter().find(|t| t.id == id)
    }
}
