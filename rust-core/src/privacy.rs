//! Privacy policy defaults + clear-data planning.
//! Enforcement is Chromium ContentSettings via the bridge patch; this
//! module owns defaults so UI, Rust and Chromium agree.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Permission {
    Allow,
    Block,
    Ask,
}

#[derive(Debug, Clone)]
pub struct PrivacyPolicy {
    pub third_party_cookies: Permission,
    pub camera: Permission,
    pub microphone: Permission,
    pub location: Permission,
    pub notifications: Permission,
    pub popups: Permission,
    pub javascript: Permission,
    pub tracking_protection: bool,
    pub https_only: bool,
    pub tracking_level: TrackingProtectionLevel,
    pub cookie_controls: CookieControls,
}

impl Default for PrivacyPolicy {
    fn default() -> Self {
        Self {
            third_party_cookies: Permission::Block,
            camera: Permission::Ask,
            microphone: Permission::Ask,
            location: Permission::Ask,
            notifications: Permission::Ask,
            popups: Permission::Block,
            javascript: Permission::Allow,
            tracking_protection: true,
            https_only: true,
            tracking_level: TrackingProtectionLevel::Standard,
            cookie_controls: CookieControls::default(),
        }
    }
}

/// Time window for clear-data (and history clearing).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TimeRange {
    LastHour,
    LastDay,
    LastWeek,
    Last4Weeks,
    AllTime,
    Custom { start: i64, end: i64 },
}

impl Default for TimeRange {
    fn default() -> Self {
        Self::AllTime
    }
}

impl TimeRange {
    /// Earliest timestamp included, given `now` (Unix seconds).
    /// None = unbounded (all time).
    pub fn cutoff(&self, now: i64) -> Option<i64> {
        const HOUR: i64 = 3600;
        const DAY: i64 = 86_400;
        match self {
            Self::LastHour => Some(now - HOUR),
            Self::LastDay => Some(now - DAY),
            Self::LastWeek => Some(now - 7 * DAY),
            Self::Last4Weeks => Some(now - 28 * DAY),
            Self::AllTime => None,
            Self::Custom { start, .. } => Some(*start),
        }
    }

    pub fn contains(&self, timestamp: i64, now: i64) -> bool {
        match self {
            Self::Custom { start, end } => timestamp >= *start && timestamp <= *end,
            _ => self.cutoff(now).map(|c| timestamp >= c).unwrap_or(true),
        }
    }

    pub fn label(&self) -> &'static str {
        match self {
            Self::LastHour => "last hour",
            Self::LastDay => "last 24 hours",
            Self::LastWeek => "last 7 days",
            Self::Last4Weeks => "last 4 weeks",
            Self::AllTime => "all time",
            Self::Custom { .. } => "custom range",
        }
    }

    pub fn parse(s: &str) -> Option<Self> {
        match s.trim().to_ascii_lowercase().as_str() {
            "hour" | "last_hour" | "last hour" => Some(Self::LastHour),
            "day" | "last_day" | "last 24 hours" => Some(Self::LastDay),
            "week" | "last_week" | "last 7 days" => Some(Self::LastWeek),
            "4weeks" | "last_4_weeks" | "last 4 weeks" => Some(Self::Last4Weeks),
            "all" | "all_time" | "all time" => Some(Self::AllTime),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy)]
pub struct ClearDataPlan {
    pub history: bool,
    pub cookies: bool,
    pub cache: bool,
    pub downloads_metadata: bool,
    pub site_settings: bool,
    pub passwords: bool,
    pub autofill: bool,
    pub range: TimeRange,
}

impl ClearDataPlan {
    pub fn everything() -> Self {
        Self {
            history: true,
            cookies: true,
            cache: true,
            downloads_metadata: true,
            site_settings: true,
            passwords: true,
            autofill: true,
            range: TimeRange::AllTime,
        }
    }

    pub fn builder() -> ClearDataBuilder {
        ClearDataBuilder::default()
    }

    /// Selected category names, for UI + the Chromium bridge call.
    pub fn categories(&self) -> Vec<&'static str> {
        let mut out = Vec::new();
        if self.history { out.push("history"); }
        if self.cookies { out.push("cookies"); }
        if self.cache { out.push("cache"); }
        if self.downloads_metadata { out.push("downloads"); }
        if self.site_settings { out.push("site_settings"); }
        if self.passwords { out.push("passwords"); }
        if self.autofill { out.push("autofill"); }
        out
    }

    pub fn is_empty(&self) -> bool {
        self.categories().is_empty()
    }
    /// Human-readable summary shown in the confirmation dialog.
    pub fn describe(&self) -> String {
        let mut parts = Vec::new();
        if self.history { parts.push("history"); }
        if self.cookies { parts.push("cookies"); }
        if self.cache { parts.push("cache"); }
        if self.downloads_metadata { parts.push("download records"); }
        if self.site_settings { parts.push("site settings"); }
        if self.passwords { parts.push("saved passwords"); }
        if self.autofill { parts.push("autofill data"); }
        if parts.is_empty() {
            "nothing".into()
        } else {
            format!("{} ({})", parts.join(", "), self.range.label())
        }
    }
}

/// Fluent builder for ClearDataPlan (the clear-data dialog state).
#[derive(Debug, Default, Clone, Copy)]
pub struct ClearDataBuilder {
    plan: ClearDataPlan,
}

impl ClearDataBuilder {
    pub fn history(mut self, v: bool) -> Self { self.plan.history = v; self }
    pub fn cookies(mut self, v: bool) -> Self { self.plan.cookies = v; self }
    pub fn cache(mut self, v: bool) -> Self { self.plan.cache = v; self }
    pub fn downloads(mut self, v: bool) -> Self { self.plan.downloads_metadata = v; self }
    pub fn site_settings(mut self, v: bool) -> Self { self.plan.site_settings = v; self }
    pub fn passwords(mut self, v: bool) -> Self { self.plan.passwords = v; self }
    pub fn autofill(mut self, v: bool) -> Self { self.plan.autofill = v; self }
    pub fn range(mut self, range: TimeRange) -> Self { self.plan.range = range; self }
    pub fn build(self) -> ClearDataPlan { self.plan }
}

impl Permission {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Allow => "allow",
            Self::Block => "block",
            Self::Ask => "ask",
        }
    }

    pub fn parse(s: &str) -> Option<Self> {
        match s.trim().to_ascii_lowercase().as_str() {
            "allow" => Some(Self::Allow),
            "block" => Some(Self::Block),
            "ask" => Some(Self::Ask),
            _ => None,
        }
    }
}

/// Tracking-protection strength (Firefox-style levels).
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum TrackingProtectionLevel {
    Off,
    Standard,
    Strict,
}

impl TrackingProtectionLevel {
    pub fn parse(s: &str) -> Option<Self> {
        match s.trim().to_ascii_lowercase().as_str() {
            "off" => Some(Self::Off),
            "standard" => Some(Self::Standard),
            "strict" => Some(Self::Strict),
            _ => None,
        }
    }

    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Off => "off",
            Self::Standard => "standard",
            Self::Strict => "strict",
        }
    }

    pub fn blocks_third_party_cookies(&self) -> bool {
        *self >= Self::Standard
    }

    pub fn blocks_fingerprinting(&self) -> bool {
        *self == Self::Strict
    }

    pub fn blocks_cryptominers(&self) -> bool {
        *self >= Self::Standard
    }

    /// Strict may break sites; UI must warn when selecting it.
    pub fn may_break_sites(&self) -> bool {
        *self == Self::Strict
    }
}

/// Cookie policy: global rules + per-host allow/block lists.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CookieControls {
    pub third_party: Permission,
    pub block_all: bool,
    pub clear_on_exit: bool,
    pub allowlist: Vec<String>,
    pub blocklist: Vec<String>,
}

impl Default for CookieControls {
    fn default() -> Self {
        Self {
            third_party: Permission::Block,
            block_all: false,
            clear_on_exit: false,
            allowlist: Vec::new(),
            blocklist: Vec::new(),
        }
    }
}

impl CookieControls {
    pub fn allow_host(&mut self, host: &str) {
        self.blocklist.retain(|h| h != host);
        if !self.allowlist.iter().any(|h| h == host) {
            self.allowlist.push(host.to_ascii_lowercase());
        }
    }

    pub fn block_host(&mut self, host: &str) {
        self.allowlist.retain(|h| h != host);
        if !self.blocklist.iter().any(|h| h == host) {
            self.blocklist.push(host.to_ascii_lowercase());
        }
    }

    /// Decide for a cookie set by `host`. Explicit lists beat globals;
    /// blocklist beats allowlist is impossible (they are kept disjoint).
    pub fn decide(&self, host: &str, is_third_party: bool) -> Permission {
        let host = host.to_ascii_lowercase();
        if self.blocklist.contains(&host) {
            return Permission::Block;
        }
        if self.allowlist.contains(&host) {
            return Permission::Allow;
        }
        if self.block_all {
            return Permission::Block;
        }
        if is_third_party {
            self.third_party
        } else {
            Permission::Allow
        }
    }
}

/// Per-site permission overrides; `None` = inherit the global policy.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SitePermissions {
    pub origin: String,
    pub camera: Option<Permission>,
    pub microphone: Option<Permission>,
    pub location: Option<Permission>,
    pub notifications: Option<Permission>,
    pub cookies: Option<Permission>,
    pub javascript: Option<Permission>,
    pub popups: Option<Permission>,
}

impl SitePermissions {
    pub fn new(origin: &str) -> Self {
        Self {
            origin: origin.to_string(),
            camera: None,
            microphone: None,
            location: None,
            notifications: None,
            cookies: None,
            javascript: None,
            popups: None,
        }
    }

    pub fn has_overrides(&self) -> bool {
        self.camera.is_some()
            || self.microphone.is_some()
            || self.location.is_some()
            || self.notifications.is_some()
            || self.cookies.is_some()
            || self.javascript.is_some()
            || self.popups.is_some()
    }
}

/// Fully-resolved permissions for one origin (override or global).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct EffectivePermissions {
    pub camera: Permission,
    pub microphone: Permission,
    pub location: Permission,
    pub notifications: Permission,
    pub cookies: Permission,
    pub javascript: Permission,
    pub popups: Permission,
}

#[derive(Debug, Clone, Default)]
pub struct SitePermissionStore {
    sites: Vec<SitePermissions>,
}

impl SitePermissionStore {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn get(&self, origin: &str) -> Option<&SitePermissions> {
        self.sites.iter().find(|s| s.origin == origin)
    }

    pub fn get_or_insert(&mut self, origin: &str) -> &mut SitePermissions {
        if let Some(pos) = self.sites.iter().position(|s| s.origin == origin) {
            &mut self.sites[pos]
        } else {
            self.sites.push(SitePermissions::new(origin));
            self.sites.last_mut().expect("just pushed")
        }
    }

    /// Set one named permission (`camera`, `microphone`, `location`,
    /// `notifications`, `cookies`, `javascript`, `popups`).
    /// `None` clears the override back to the global default.
    pub fn set(&mut self, origin: &str, name: &str, value: Option<Permission>) -> bool {
        let site = self.get_or_insert(origin);
        match name {
            "camera" => site.camera = value,
            "microphone" => site.microphone = value,
            "location" => site.location = value,
            "notifications" => site.notifications = value,
            "cookies" => site.cookies = value,
            "javascript" => site.javascript = value,
            "popups" => site.popups = value,
            _ => return false,
        }
        true
    }

    pub fn effective(&self, origin: &str, policy: &PrivacyPolicy) -> EffectivePermissions {
        let site = self.get(origin);
        EffectivePermissions {
            camera: site.and_then(|s| s.camera).unwrap_or(policy.camera),
            microphone: site.and_then(|s| s.microphone).unwrap_or(policy.microphone),
            location: site.and_then(|s| s.location).unwrap_or(policy.location),
            notifications: site
                .and_then(|s| s.notifications)
                .unwrap_or(policy.notifications),
            cookies: site
                .and_then(|s| s.cookies)
                .unwrap_or(policy.cookie_controls.third_party),
            javascript: site.and_then(|s| s.javascript).unwrap_or(policy.javascript),
            popups: site.and_then(|s| s.popups).unwrap_or(policy.popups),
        }
    }

    pub fn clear_site(&mut self, origin: &str) -> bool {
        match self.sites.iter().position(|s| s.origin == origin) {
            Some(pos) => {
                self.sites.remove(pos);
                true
            }
            None => false,
        }
    }

    pub fn clear_all(&mut self) {
        self.sites.clear();
    }

    pub fn origins(&self) -> Vec<&str> {
        self.sites.iter().map(|s| s.origin.as_str()).collect()
    }
}

impl PrivacyPolicy {
    /// Set tracking level, keeping the legacy bool in sync.
    pub fn set_tracking_level(&mut self, level: TrackingProtectionLevel) {
        self.tracking_level = level;
        self.tracking_protection = level != TrackingProtectionLevel::Off;
        if level.blocks_third_party_cookies() {
            self.third_party_cookies = Permission::Block;
            self.cookie_controls.third_party = Permission::Block;
        }
    }
}
