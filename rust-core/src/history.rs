//! Browsing history: visits, search, frecency ranking, top sites.
//! Timestamps are Unix seconds supplied by the caller (testable, and the
//! Android layer owns the clock). Private tabs must never be recorded —
//! that gate lives at the call site, mirroring tabs.rs.

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Visit {
    pub url: String,
    pub title: String,
    pub visited_at: i64,
    /// True when the user typed the URL (stronger frecency signal).
    pub typed: bool,
}

#[derive(Debug, Clone, PartialEq)]
pub struct HistoryEntry {
    pub url: String,
    pub title: String,
    pub visit_count: usize,
    pub typed_count: usize,
    pub first_visit: i64,
    pub last_visit: i64,
    pub frecency: f64,
}

#[derive(Debug, Clone)]
pub struct History {
    visits: Vec<Visit>,
    /// Cap on stored visits; oldest are dropped first. 0 = unlimited.
    pub max_visits: usize,
}

impl Default for History {
    fn default() -> Self {
        Self::new()
    }
}

impl History {
    pub fn new() -> Self {
        Self { visits: Vec::new(), max_visits: 10_000 }
    }

    pub fn record(&mut self, url: &str, title: &str, visited_at: i64) {
        self.record_typed(url, title, visited_at, false);
    }

    pub fn record_typed(&mut self, url: &str, title: &str, visited_at: i64, typed: bool) {
        // Internal pages are not history.
        if url.starts_with("about:") || url.starts_with("beeroom://") {
            return;
        }
        self.visits.push(Visit {
            url: url.to_string(),
            title: title.to_string(),
            visited_at,
            typed,
        });
        if self.max_visits > 0 && self.visits.len() > self.max_visits {
            let excess = self.visits.len() - self.max_visits;
            self.visits.drain(..excess);
        }
    }

    pub fn visits(&self) -> &[Visit] {
        &self.visits
    }

    pub fn len(&self) -> usize {
        self.visits.len()
    }

    pub fn is_empty(&self) -> bool {
        self.visits.is_empty()
    }

    /// Recency weight for a visit of a given age (Firefox-style buckets).
    fn recency_weight(age_secs: i64) -> f64 {
        const HOUR: i64 = 3600;
        const DAY: i64 = 86_400;
        match age_secs {
            i64::MIN..=HOUR => 100.0,
            x if x <= DAY => 70.0,
            x if x <= 7 * DAY => 50.0,
            x if x <= 30 * DAY => 30.0,
            x if x <= 90 * DAY => 10.0,
            _ => 1.0,
        }
    }

    /// Frecency = sum over visits of recency weight (typed counts double).
    pub fn frecency(&self, url: &str, now: i64) -> f64 {
        self.visits
            .iter()
            .filter(|v| v.url == url)
            .map(|v| {
                Self::recency_weight(now - v.visited_at) * if v.typed { 2.0 } else { 1.0 }
            })
            .sum()
    }

    /// Aggregated entries, frecency-ranked (highest first).
    pub fn entries(&self, now: i64) -> Vec<HistoryEntry> {
        let mut out: Vec<HistoryEntry> = Vec::new();
        for v in &self.visits {
            match out.iter_mut().find(|e| e.url == v.url) {
                Some(e) => {
                    e.visit_count += 1;
                    if v.typed {
                        e.typed_count += 1;
                    }
                    e.first_visit = e.first_visit.min(v.visited_at);
                    if v.visited_at >= e.last_visit {
                        e.last_visit = v.visited_at;
                        if !v.title.is_empty() {
                            e.title = v.title.clone();
                        }
                    }
                }
                None => out.push(HistoryEntry {
                    url: v.url.clone(),
                    title: v.title.clone(),
                    visit_count: 1,
                    typed_count: usize::from(v.typed),
                    first_visit: v.visited_at,
                    last_visit: v.visited_at,
                    frecency: 0.0,
                }),
            }
        }
        for e in &mut out {
            e.frecency = self.frecency(&e.url, now);
        }
        out.sort_by(|a, b| {
            b.frecency
                .partial_cmp(&a.frecency)
                .unwrap_or(std::cmp::Ordering::Equal)
                .then(b.last_visit.cmp(&a.last_visit))
        });
        out
    }

    /// Substring search over title/URL, frecency-ranked.
    pub fn search(&self, query: &str, now: i64) -> Vec<HistoryEntry> {
        let q = query.trim().to_ascii_lowercase();
        if q.is_empty() {
            return Vec::new();
        }
        self.entries(now)
            .into_iter()
            .filter(|e| {
                e.title.to_ascii_lowercase().contains(&q)
                    || e.url.to_ascii_lowercase().contains(&q)
            })
            .collect()
    }

    pub fn most_visited(&self, limit: usize, now: i64) -> Vec<HistoryEntry> {
        self.entries(now).into_iter().take(limit).collect()
    }

    /// Top sites for the new-tab page: one entry per host, frecency-ranked.
    /// Returns (host, representative_url, title, frecency).
    pub fn top_sites(&self, limit: usize, now: i64) -> Vec<(String, String, String, f64)> {
        let mut sites: Vec<(String, String, String, f64)> = Vec::new();
        for entry in self.entries(now) {
            let host = host_of(&entry.url);
            if host.is_empty() {
                continue;
            }
            match sites.iter_mut().find(|s| s.0 == host) {
                Some(s) => s.3 += entry.frecency,
                None => sites.push((host, entry.url, entry.title, entry.frecency)),
            }
        }
        sites.sort_by(|a, b| b.3.partial_cmp(&a.3).unwrap_or(std::cmp::Ordering::Equal));
        sites.truncate(limit);
        sites
    }

    pub fn visits_between(&self, start: i64, end: i64) -> Vec<&Visit> {
        self.visits
            .iter()
            .filter(|v| v.visited_at >= start && v.visited_at <= end)
            .collect()
    }

    /// Delete visits in [start, end]. Returns how many were removed.
    pub fn clear_range(&mut self, start: i64, end: i64) -> usize {
        let before = self.visits.len();
        self.visits.retain(|v| v.visited_at < start || v.visited_at > end);
        before - self.visits.len()
    }

    /// Delete visits at or after `cutoff` (e.g. "last hour" clear).
    pub fn clear_since(&mut self, cutoff: i64) -> usize {
        self.clear_range(cutoff, i64::MAX)
    }

    pub fn clear_url(&mut self, url: &str) -> usize {
        let before = self.visits.len();
        self.visits.retain(|v| v.url != url);
        before - self.visits.len()
    }

    pub fn clear_host(&mut self, host: &str) -> usize {
        let before = self.visits.len();
        self.visits.retain(|v| host_of(&v.url) != host);
        before - self.visits.len()
    }

    pub fn clear_all(&mut self) -> usize {
        let n = self.visits.len();
        self.visits.clear();
        n
    }
}

/// Extract the host from a URL (`https://user@sub.example.com:8443/x`
/// -> `sub.example.com`). Empty string when there is no host.
pub fn host_of(url: &str) -> String {
    let rest = match url.split_once("://") {
        Some((_, r)) => r,
        None => return String::new(),
    };
    let authority = rest.split(['/', '?', '#']).next().unwrap_or("");
    let authority = authority.rsplit('@').next().unwrap_or(authority);
    if authority.starts_with('[') {
        return authority
            .find(']')
            .map(|e| authority[..=e].to_string())
            .unwrap_or_else(|| authority.to_string());
    }
    authority
        .split(':')
        .next()
        .unwrap_or("")
        .to_ascii_lowercase()
}
