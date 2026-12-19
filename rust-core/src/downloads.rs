//! Download metadata model + state machine.
//! Bytes are fetched by Chromium's download service; Rust tracks state
//! for the manager UI and notifications.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DownloadState {
    Pending,
    Active,
    Paused,
    Completed,
    Failed,
    Cancelled,
}

#[derive(Debug, Clone)]
pub struct Download {
    pub id: u64,
    pub url: String,
    pub filename: String,
    pub total_bytes: Option<u64>,
    pub received_bytes: u64,
    pub state: DownloadState,
    pub error: Option<String>,
    /// Smoothed throughput (bytes/sec), updated via `update_speed`.
    pub speed_bps: Option<f64>,
    pub retries: u32,
    pub created_at: i64,
}

impl Download {
    pub fn new(id: u64, url: &str, filename: &str) -> Self {
        Self {
            id,
            url: url.to_string(),
            filename: filename.to_string(),
            total_bytes: None,
            received_bytes: 0,
            state: DownloadState::Pending,
            error: None,
            speed_bps: None,
            retries: 0,
            created_at: 0,
        }
    }

    pub fn progress(&self) -> Option<f64> {
        self.total_bytes
            .filter(|t| *t > 0)
            .map(|t| (self.received_bytes as f64 / t as f64).clamp(0.0, 1.0))
    }

    pub fn pause(&mut self) -> bool {
        if self.state == DownloadState::Active {
            self.state = DownloadState::Paused;
            true
        } else {
            false
        }
    }

    pub fn resume(&mut self) -> bool {
        if self.state == DownloadState::Paused || self.state == DownloadState::Failed {
            self.state = DownloadState::Active;
            self.error = None;
            true
        } else {
            false
        }
    }

    pub fn on_bytes(&mut self, received: u64, total: Option<u64>) {
        self.received_bytes = received;
        if total.is_some() {
            self.total_bytes = total;
        }
        if self.state == DownloadState::Pending {
            self.state = DownloadState::Active;
        }
        if let Some(t) = self.total_bytes {
            if t > 0 && received >= t {
                self.state = DownloadState::Completed;
            }
        }
    }

    pub fn fail(&mut self, error: &str) {
        self.state = DownloadState::Failed;
        self.error = Some(error.to_string());
    }

    pub fn cancel(&mut self) -> bool {
        if self.is_terminal() {
            return false;
        }
        self.state = DownloadState::Cancelled;
        self.speed_bps = None;
        true
    }

    pub fn is_terminal(&self) -> bool {
        matches!(
            self.state,
            DownloadState::Completed | DownloadState::Failed | DownloadState::Cancelled
        )
    }

    /// Pending -> Active (manager calls this when a slot frees up).
    pub fn start(&mut self) -> bool {
        if self.state == DownloadState::Pending {
            self.state = DownloadState::Active;
            true
        } else {
            false
        }
    }

    /// Failed/Cancelled -> Pending for another attempt. Received bytes
    /// are kept so the engine can resume with a Range request.
    pub fn retry(&mut self) -> bool {
        if matches!(self.state, DownloadState::Failed | DownloadState::Cancelled) {
            self.state = DownloadState::Pending;
            self.error = None;
            self.retries += 1;
            true
        } else {
            false
        }
    }

    pub fn remaining_bytes(&self) -> Option<u64> {
        self.total_bytes.map(|t| t.saturating_sub(self.received_bytes))
    }

    /// Feed a throughput sample; stored as an EWMA (alpha 0.3) so the
    /// UI speed/ETA does not jitter.
    pub fn update_speed(&mut self, bytes_in_interval: u64, interval_secs: f64) {
        if interval_secs <= 0.0 {
            return;
        }
        let sample = bytes_in_interval as f64 / interval_secs;
        self.speed_bps = Some(match self.speed_bps {
            Some(prev) => prev * 0.7 + sample * 0.3,
            None => sample,
        });
    }

    /// Seconds remaining at the current smoothed speed, if knowable.
    pub fn eta_seconds(&self) -> Option<f64> {
        match (self.remaining_bytes(), self.speed_bps) {
            (Some(0), _) => Some(0.0),
            (Some(remaining), Some(speed)) => eta_seconds(remaining, speed),
            _ => None,
        }
    }
}

/// ETA in seconds for `remaining` bytes at `speed_bps`; None if speed
/// is zero/unknown (never divide by zero into an infinite ETA display).
pub fn eta_seconds(remaining: u64, speed_bps: f64) -> Option<f64> {
    if speed_bps <= 0.0 || !speed_bps.is_finite() {
        None
    } else {
        Some(remaining as f64 / speed_bps)
    }
}

pub fn format_speed(bps: f64) -> String {
    const UNITS: [&str; 5] = ["B/s", "KB/s", "MB/s", "GB/s", "TB/s"];
    let mut value = bps.max(0.0);
    let mut unit = 0;
    while value >= 1024.0 && unit < UNITS.len() - 1 {
        value /= 1024.0;
        unit += 1;
    }
    if unit == 0 {
        format!("{value:.0} {}", UNITS[unit])
    } else {
        format!("{value:.1} {}", UNITS[unit])
    }
}

pub fn format_eta(seconds: f64) -> String {
    if !seconds.is_finite() || seconds < 0.0 {
        return "--".into();
    }
    let total = seconds.round() as u64;
    let (h, m, s) = (total / 3600, (total % 3600) / 60, total % 60);
    if h > 0 {
        format!("{h}h {m}m")
    } else if m > 0 {
        format!("{m}m {s}s")
    } else {
        format!("{s}s")
    }
}

/// Sanitise a filename for scoped storage / any filesystem: strips
/// directory components, illegal characters, leading dots, Windows
/// reserved names; truncates to 200 chars preserving the extension.
pub fn sanitize_filename(name: &str) -> String {
    let base = name.rsplit(['/', '\\']).next().unwrap_or(name);
    let mut clean: String = base
        .chars()
        .map(|c| {
            if c.is_control() || matches!(c, '<' | '>' | ':' | '"' | '|' | '?' | '*') {
                '_'
            } else {
                c
            }
        })
        .collect();
    clean = clean.trim().trim_start_matches('.').trim_end_matches(['.', ' ']).to_string();
    if clean.is_empty() {
        return "download".into();
    }
    let stem = clean.split('.').next().unwrap_or("").to_ascii_uppercase();
    if matches!(
        stem.as_str(),
        "CON" | "PRN" | "AUX" | "NUL"
            | "COM1" | "COM2" | "COM3" | "COM4" | "COM5" | "COM6" | "COM7" | "COM8" | "COM9"
            | "LPT1" | "LPT2" | "LPT3" | "LPT4" | "LPT5" | "LPT6" | "LPT7" | "LPT8" | "LPT9"
    ) {
        clean = format!("_{clean}");
    }
    if clean.chars().count() > 200 {
        let (stem_part, ext) = split_extension(&clean);
        let keep = 200usize.saturating_sub(ext.chars().count());
        let truncated: String = stem_part.chars().take(keep).collect();
        clean = format!("{truncated}{ext}");
    }
    clean
}

fn split_extension(name: &str) -> (&str, &str) {
    match name.rfind('.') {
        Some(pos) if pos > 0 => (&name[..pos], &name[pos..]),
        _ => (name, ""),
    }
}

/// `file.zip` -> `file (1).zip` -> `file (2).zip` until unused.
pub fn duplicate_name(name: &str, existing: &[String]) -> String {
    if !existing.iter().any(|e| e == name) {
        return name.to_string();
    }
    let (stem, ext) = split_extension(name);
    for n in 1.. {
        let candidate = format!("{stem} ({n}){ext}");
        if !existing.iter().any(|e| e == &candidate) {
            return candidate;
        }
    }
    unreachable!()
}

/// Queueing download manager: at most `max_concurrent` Active at once,
/// the rest stay Pending in FIFO order. `pump()` promotes after any
/// state change (complete/fail/cancel/pause frees a slot).
#[derive(Debug, Clone)]
pub struct DownloadManager {
    items: Vec<Download>,
    next_id: u64,
    pub max_concurrent: usize,
}

impl Default for DownloadManager {
    fn default() -> Self {
        Self::new(3)
    }
}

impl DownloadManager {
    pub fn new(max_concurrent: usize) -> Self {
        Self { items: Vec::new(), next_id: 1, max_concurrent: max_concurrent.max(1) }
    }

    /// Enqueue; filename is sanitised and de-duplicated against the
    /// downloads already tracked. Returns the new id.
    pub fn enqueue(&mut self, url: &str, filename: &str, created_at: i64) -> u64 {
        let existing: Vec<String> = self.items.iter().map(|d| d.filename.clone()).collect();
        let name = duplicate_name(&sanitize_filename(filename), &existing);
        let id = self.next_id;
        self.next_id += 1;
        let mut download = Download::new(id, url, &name);
        download.created_at = created_at;
        self.items.push(download);
        self.pump();
        id
    }

    pub fn active_count(&self) -> usize {
        self.items.iter().filter(|d| d.state == DownloadState::Active).count()
    }

    /// Promote Pending downloads while slots are free. Returns promoted ids.
    pub fn pump(&mut self) -> Vec<u64> {
        let mut promoted = Vec::new();
        let active = self.active_count();
        for item in &mut self.items {
            if active + promoted.len() >= self.max_concurrent {
                break;
            }
            if item.state == DownloadState::Pending && item.start() {
                promoted.push(item.id);
            }
        }
        promoted
    }

    pub fn get(&self, id: u64) -> Option<&Download> {
        self.items.iter().find(|d| d.id == id)
    }

    pub fn get_mut(&mut self, id: u64) -> Option<&mut Download> {
        self.items.iter_mut().find(|d| d.id == id)
    }

    pub fn list(&self) -> &[Download] {
        &self.items
    }

    pub fn by_state(&self, state: DownloadState) -> Vec<&Download> {
        self.items.iter().filter(|d| d.state == state).collect()
    }

    pub fn pause(&mut self, id: u64) -> bool {
        let done = self.get_mut(id).map(|d| d.pause()).unwrap_or(false);
        if done {
            self.pump();
        }
        done
    }

    pub fn resume(&mut self, id: u64) -> bool {
        // Resume goes through the queue so concurrency limits hold.
        let done = match self.get_mut(id) {
            Some(d) if d.state == DownloadState::Paused => {
                d.state = DownloadState::Pending;
                true
            }
            _ => false,
        };
        if done {
            self.pump();
        }
        done
    }

    pub fn cancel(&mut self, id: u64) -> bool {
        let done = self.get_mut(id).map(|d| d.cancel()).unwrap_or(false);
        if done {
            self.pump();
        }
        done
    }

    pub fn retry(&mut self, id: u64) -> bool {
        let done = self.get_mut(id).map(|d| d.retry()).unwrap_or(false);
        if done {
            self.pump();
        }
        done
    }

    pub fn remove(&mut self, id: u64) -> bool {
        match self.items.iter().position(|d| d.id == id) {
            Some(pos) => {
                self.items.remove(pos);
                self.pump();
                true
            }
            None => false,
        }
    }

    pub fn clear_completed(&mut self) -> usize {
        let before = self.items.len();
        self.items.retain(|d| d.state != DownloadState::Completed);
        before - self.items.len()
    }

    /// Aggregate progress over downloads with known totals.
    pub fn total_progress(&self) -> Option<f64> {
        let (mut received, mut total) = (0u64, 0u64);
        for d in &self.items {
            if let Some(t) = d.total_bytes {
                received += d.received_bytes.min(t);
                total += t;
            }
        }
        (total > 0).then(|| received as f64 / total as f64)
    }
}

/// Suggest a filename from a URL path, sanitised for scoped storage.
pub fn filename_from_url(url: &str) -> String {
    let path = url.split(['?', '#']).next().unwrap_or(url);
    let last = path.rsplit('/').next().unwrap_or("");
    let clean: String = last
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_') { c } else { '_' })
        .collect();
    if clean.is_empty() || clean == "." {
        "download".into()
    } else {
        clean
    }
}
