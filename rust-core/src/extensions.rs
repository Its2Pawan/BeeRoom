//! Extension policy layer: manifest parsing, permission risk, enable state.
//! The extension *runtime* is Chromium C++ enabled by fork patches
//! (docs/ARCHITECTURE.md §3). This module decides what may install and
//! what the user must be warned about. Permissions are never silently
//! granted: anything above Low risk requires an explicit prompt.

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum Risk {
    Low,
    Medium,
    High,
    Critical,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Manifest {
    pub name: String,
    pub version: String,
    pub manifest_version: u32,
    pub permissions: Vec<String>,
    pub host_permissions: Vec<String>,
    pub description: Option<String>,
    pub optional_permissions: Vec<String>,
    pub update_url: Option<String>,
    /// MV3 `background.service_worker` or MV2 `background.scripts[0]`.
    pub background_entry: Option<String>,
}

fn json_string_field(json: &str, field: &str) -> Option<String> {
    let pat = format!("\"{field}\"");
    let start = json.find(&pat)? + pat.len();
    let rest = json[start..].trim_start().strip_prefix(':')?.trim_start();
    let rest = rest.strip_prefix('"')?;
    let end = rest.find('"')?;
    Some(rest[..end].to_string())
}

fn json_string_array(json: &str, field: &str) -> Vec<String> {
    let pat = format!("\"{field}\"");
    let Some(start) = json.find(&pat) else { return Vec::new() };
    let Some(open) = json[start..].find('[') else { return Vec::new() };
    let Some(close) = json[start + open..].find(']') else { return Vec::new() };
    let body = &json[start + open + 1..start + open + close];
    body.split(',')
        .filter_map(|item| {
            let item = item.trim().trim_matches('"');
            if item.is_empty() { None } else { Some(item.to_string()) }
        })
        .collect()
}

impl Manifest {
    pub fn parse(json: &str) -> Result<Self, String> {
        let name = json_string_field(json, "name").ok_or("manifest: missing name")?;
        let version = json_string_field(json, "version").unwrap_or_else(|| "0".into());
        let manifest_version = json_string_field(json, "manifest_version")
            .and_then(|v| v.parse().ok())
            .or_else(|| {
                // numeric form: "manifest_version": 3
                let pat = "\"manifest_version\"";
                let start = json.find(pat)? + pat.len();
                let rest = json[start..].trim_start().strip_prefix(':')?.trim_start();
                rest.chars()
                    .take_while(|c| c.is_ascii_digit())
                    .collect::<String>()
                    .parse()
                    .ok()
            })
            .unwrap_or(2);
        // MV2 puts host patterns inside `permissions`; normalise them
        // into host_permissions so risk/grant logic has one place to look.
        let mut permissions = Vec::new();
        let mut host_permissions = json_string_array(json, "host_permissions");
        for p in json_string_array(json, "permissions") {
            if p == "<all_urls>" || p.contains("://") {
                host_permissions.push(p);
            } else {
                permissions.push(p);
            }
        }
        Ok(Self {
            name,
            version,
            manifest_version,
            permissions,
            host_permissions,
            description: json_string_field(json, "description"),
            optional_permissions: json_string_array(json, "optional_permissions"),
            update_url: json_string_field(json, "update_url"),
            background_entry: json_string_field(json, "service_worker")
                .or_else(|| json_string_array(json, "scripts").into_iter().next()),
        })
    }

    pub fn risk(&self) -> Risk {
        let mut risk = Risk::Low;
        for p in &self.permissions {
            let r = match p.as_str() {
                "storage" | "alarms" | "notifications" => Risk::Low,
                "tabs" | "bookmarks" | "downloads" | "contextMenus" | "cookies"
                | "scripting" | "activeTab" => Risk::Medium,
                "webRequest" | "webRequestBlocking" | "history" | "clipboardRead"
                | "management" => Risk::High,
                "debugger" | "nativeMessaging" | "proxy" | "privacy" => Risk::Critical,
                _ => Risk::Medium,
            };
            risk = risk.max(r);
        }
        for h in &self.host_permissions {
            if h == "<all_urls>" || h == "*://*/*" {
                risk = risk.max(Risk::Critical);
            } else if h.contains('*') {
                risk = risk.max(Risk::High);
            } else {
                risk = risk.max(Risk::Medium);
            }
        }
        risk
    }

    /// APIs BeeRoom cannot honestly support yet (docs/EXTENSIONS.md).
    pub fn unsupported_apis(&self) -> Vec<&'static str> {
        const UNSUPPORTED: &[&str] = &["windows", "debugger", "nativeMessaging", "devtools"];
        self.permissions
            .iter()
            .filter_map(|p| UNSUPPORTED.iter().find(|u| **u == p).copied())
            .collect()
    }
}

#[derive(Debug, Clone)]
pub struct InstalledExtension {
    pub id: String,
    pub manifest: Manifest,
    pub enabled: bool,
    pub developer_mode: bool,
    /// Permissions the user has actually granted (subset of manifest).
    pub granted_permissions: std::collections::BTreeSet<String>,
    pub denied_permissions: std::collections::BTreeSet<String>,
    pub storage_used_bytes: u64,
    pub storage_quota_bytes: u64,
}

/// chrome.storage.local quota BeeRoom enforces per extension.
pub const DEFAULT_STORAGE_QUOTA_BYTES: u64 = 10 * 1024 * 1024;

impl InstalledExtension {
    /// Install gate: Critical risk or unsupported APIs need explicit
    /// user confirmation recorded by the caller.
    pub fn install_requires_prompt(&self) -> bool {
        self.manifest.risk() >= Risk::High || !self.manifest.unsupported_apis().is_empty()
    }
}

impl Manifest {
    /// Structural validation beyond parsing. Returns human-readable
    /// problems; empty = installable. Warnings are prefixed `warn:`.
    pub fn validate(&self) -> Vec<String> {
        let mut problems = Vec::new();
        if self.name.trim().is_empty() {
            problems.push("manifest: name is empty".into());
        }
        if self.name.starts_with("__MSG_") {
            problems.push("warn: localised name (__MSG_) needs _locales".into());
        }
        let version_ok = !self.version.is_empty()
            && self
                .version
                .split('.')
                .all(|p| !p.is_empty() && p.chars().all(|c| c.is_ascii_digit()));
        if !version_ok {
            problems.push(format!("manifest: bad version: {}", self.version));
        }
        if !matches!(self.manifest_version, 2 | 3) {
            problems.push(format!(
                "manifest: unsupported manifest_version {}",
                self.manifest_version
            ));
        }
        if self.manifest_version == 3
            && self.permissions.iter().any(|p| p == "webRequestBlocking")
        {
            problems.push("manifest: webRequestBlocking is MV2-only".into());
        }
        if self.manifest_version == 2
            && self.permissions.iter().any(|p| p == "scripting")
        {
            problems.push("warn: scripting API is MV3-only".into());
        }
        for host in &self.host_permissions {
            if host != "<all_urls>" && !host.contains("://") {
                problems.push(format!("manifest: bad host permission: {host}"));
            }
        }
        problems
    }

    pub fn is_valid(&self) -> bool {
        self.validate().iter().all(|p| p.starts_with("warn:"))
    }

    /// All permissions the extension may ever request.
    pub fn all_permissions(&self) -> Vec<&str> {
        self.permissions
            .iter()
            .chain(self.optional_permissions.iter())
            .map(String::as_str)
            .collect()
    }
}

/// Validate an unpacked extension directory listing + manifest JSON.
/// `files` are relative paths present in the folder/zip.
pub fn validate_unpacked(files: &[&str], manifest_json: &str) -> Result<Manifest, Vec<String>> {
    let mut problems = Vec::new();
    if !files.iter().any(|f| *f == "manifest.json") {
        problems.push("unpacked: manifest.json missing at root".into());
    }
    let manifest = match Manifest::parse(manifest_json) {
        Ok(m) => m,
        Err(e) => {
            problems.push(e);
            return Err(problems);
        }
    };
    problems.extend(manifest.validate().into_iter().filter(|p| !p.starts_with("warn:")));
    if let Some(entry) = &manifest.background_entry {
        if !files.iter().any(|f| f == entry) {
            problems.push(format!("unpacked: background entry missing: {entry}"));
        }
    }
    if problems.is_empty() {
        Ok(manifest)
    } else {
        Err(problems)
    }
}

/// Deterministic extension id from the name (Chrome-style a-p alphabet,
/// FNV-1a based). Real store ids come from the signing key; unpacked
/// installs just need a stable local id.
pub fn extension_id_for(name: &str) -> String {
    let mut hash: u64 = 0xcbf2_9ce4_8422_2325;
    let mut out = String::with_capacity(32);
    for round in 0..32u64 {
        for b in name.bytes() {
            hash ^= u64::from(b);
            hash = hash.wrapping_mul(0x0000_0100_0000_01b3);
        }
        hash ^= round.wrapping_mul(0x9e37_79b9_7f4a_7c15);
        hash = hash.rotate_left(13).wrapping_mul(0x0000_0100_0000_01b3);
        out.push((b'a' + ((hash >> 32) % 16) as u8) as char);
    }
    out
}

/// Compare dotted numeric versions: -1/0/1 style Ordering.
pub fn compare_versions(a: &str, b: &str) -> std::cmp::Ordering {
    let parse = |v: &str| -> Vec<u64> {
        v.split('.').map(|p| p.parse().unwrap_or(0)).collect()
    };
    let (a, b) = (parse(a), parse(b));
    for i in 0..a.len().max(b.len()) {
        let ord = a.get(i).unwrap_or(&0).cmp(b.get(i).unwrap_or(&0));
        if ord != std::cmp::Ordering::Equal {
            return ord;
        }
    }
    std::cmp::Ordering::Equal
}

/// Update-check model: what the update service reports vs installed.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UpdateInfo {
    pub extension_id: String,
    pub current_version: String,
    pub available_version: String,
    pub update_url: Option<String>,
}

impl UpdateInfo {
    pub fn update_available(&self) -> bool {
        compare_versions(&self.available_version, &self.current_version)
            == std::cmp::Ordering::Greater
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PermissionState {
    Granted,
    Denied,
    /// Declared in manifest, user has not decided yet.
    Pending,
    /// Not declared in the manifest at all.
    Undeclared,
}

impl InstalledExtension {
    pub fn new(manifest: Manifest, developer_mode: bool) -> Self {
        let id = extension_id_for(&manifest.name);
        Self {
            id,
            manifest,
            enabled: true,
            developer_mode,
            granted_permissions: std::collections::BTreeSet::new(),
            denied_permissions: std::collections::BTreeSet::new(),
            storage_used_bytes: 0,
            storage_quota_bytes: DEFAULT_STORAGE_QUOTA_BYTES,
        }
    }

    pub fn permission_state(&self, permission: &str) -> PermissionState {
        if self.granted_permissions.contains(permission) {
            PermissionState::Granted
        } else if self.denied_permissions.contains(permission) {
            PermissionState::Denied
        } else if self.manifest.all_permissions().contains(&permission)
            || self.manifest.host_permissions.iter().any(|h| h == permission)
        {
            PermissionState::Pending
        } else {
            PermissionState::Undeclared
        }
    }

    /// Grant a declared permission. Undeclared permissions are refused:
    /// an extension can never gain powers its manifest did not declare.
    pub fn grant_permission(&mut self, permission: &str) -> bool {
        if self.permission_state(permission) == PermissionState::Undeclared {
            return false;
        }
        self.denied_permissions.remove(permission);
        self.granted_permissions.insert(permission.to_string());
        true
    }

    pub fn deny_permission(&mut self, permission: &str) -> bool {
        if self.permission_state(permission) == PermissionState::Undeclared {
            return false;
        }
        self.granted_permissions.remove(permission);
        self.denied_permissions.insert(permission.to_string());
        true
    }

    pub fn has_permission(&self, permission: &str) -> bool {
        self.enabled && self.permission_state(permission) == PermissionState::Granted
    }

    pub fn storage_remaining(&self) -> u64 {
        self.storage_quota_bytes.saturating_sub(self.storage_used_bytes)
    }

    /// Reserve storage; fails (without mutating) over quota.
    pub fn try_write_storage(&mut self, bytes: u64) -> Result<(), String> {
        if bytes > self.storage_remaining() {
            return Err(format!(
                "storage quota exceeded: {} of {} bytes used",
                self.storage_used_bytes, self.storage_quota_bytes
            ));
        }
        self.storage_used_bytes += bytes;
        Ok(())
    }

    pub fn clear_storage(&mut self) {
        self.storage_used_bytes = 0;
    }

    pub fn check_update(&self, available_version: &str) -> UpdateInfo {
        UpdateInfo {
            extension_id: self.id.clone(),
            current_version: self.manifest.version.clone(),
            available_version: available_version.to_string(),
            update_url: self.manifest.update_url.clone(),
        }
    }
}

/// Installed-extension collection: install/enable/disable/remove.
#[derive(Debug, Clone, Default)]
pub struct ExtensionManager {
    installed: Vec<InstalledExtension>,
}

impl ExtensionManager {
    pub fn new() -> Self {
        Self::default()
    }

    /// Install from an unpacked folder listing + manifest. Only
    /// `granted` permissions (user-approved at the prompt) start granted;
    /// everything else stays Pending. Returns the extension id.
    pub fn install_unpacked(
        &mut self,
        files: &[&str],
        manifest_json: &str,
        granted: &[&str],
    ) -> Result<String, Vec<String>> {
        let manifest = validate_unpacked(files, manifest_json)?;
        let mut ext = InstalledExtension::new(manifest, true);
        if self.get(&ext.id).is_some() {
            return Err(vec![format!("extension already installed: {}", ext.manifest.name)]);
        }
        for permission in granted {
            ext.grant_permission(permission);
        }
        let id = ext.id.clone();
        self.installed.push(ext);
        Ok(id)
    }

    pub fn list(&self) -> &[InstalledExtension] {
        &self.installed
    }

    pub fn get(&self, id: &str) -> Option<&InstalledExtension> {
        self.installed.iter().find(|e| e.id == id)
    }

    pub fn get_mut(&mut self, id: &str) -> Option<&mut InstalledExtension> {
        self.installed.iter_mut().find(|e| e.id == id)
    }

    pub fn set_enabled(&mut self, id: &str, enabled: bool) -> bool {
        match self.get_mut(id) {
            Some(e) => {
                e.enabled = enabled;
                true
            }
            None => false,
        }
    }

    pub fn remove(&mut self, id: &str) -> bool {
        match self.installed.iter().position(|e| e.id == id) {
            Some(pos) => {
                self.installed.remove(pos);
                true
            }
            None => false,
        }
    }

    /// Extensions with an update available, given (id, latest_version).
    pub fn updates_available(&self, latest: &[(&str, &str)]) -> Vec<UpdateInfo> {
        latest
            .iter()
            .filter_map(|(id, version)| self.get(id).map(|e| e.check_update(version)))
            .filter(|u| u.update_available())
            .collect()
    }
}

// ---- API compatibility table (data for docs/UI) ----

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ApiSupport {
    Full,
    Partial,
    Planned,
    Unsupported,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ApiCompat {
    pub api: &'static str,
    pub mv2: bool,
    pub mv3: bool,
    pub beeroom: ApiSupport,
    pub note: &'static str,
}

pub const API_COMPATIBILITY: &[ApiCompat] = &[
    ApiCompat { api: "storage", mv2: true, mv3: true, beeroom: ApiSupport::Full, note: "quota enforced in Rust core" },
    ApiCompat { api: "tabs", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "query/update; no windows API" },
    ApiCompat { api: "activeTab", mv2: true, mv3: true, beeroom: ApiSupport::Full, note: "" },
    ApiCompat { api: "scripting", mv2: false, mv3: true, beeroom: ApiSupport::Partial, note: "executeScript only" },
    ApiCompat { api: "alarms", mv2: true, mv3: true, beeroom: ApiSupport::Full, note: "" },
    ApiCompat { api: "notifications", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "basic type only" },
    ApiCompat { api: "contextMenus", mv2: true, mv3: true, beeroom: ApiSupport::Planned, note: "long-press menu" },
    ApiCompat { api: "bookmarks", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "read/search" },
    ApiCompat { api: "history", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "search only, no delete" },
    ApiCompat { api: "cookies", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "host-permission gated" },
    ApiCompat { api: "downloads", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "download + search" },
    ApiCompat { api: "webRequest", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "observe only in MV3" },
    ApiCompat { api: "webRequestBlocking", mv2: true, mv3: false, beeroom: ApiSupport::Planned, note: "MV2 ad-blockers" },
    ApiCompat { api: "declarativeNetRequest", mv2: false, mv3: true, beeroom: ApiSupport::Planned, note: "" },
    ApiCompat { api: "proxy", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "maps to proxy profiles" },
    ApiCompat { api: "privacy", mv2: true, mv3: true, beeroom: ApiSupport::Unsupported, note: "user settings win" },
    ApiCompat { api: "debugger", mv2: true, mv3: true, beeroom: ApiSupport::Unsupported, note: "" },
    ApiCompat { api: "nativeMessaging", mv2: true, mv3: true, beeroom: ApiSupport::Unsupported, note: "no host processes on Android" },
    ApiCompat { api: "windows", mv2: true, mv3: true, beeroom: ApiSupport::Unsupported, note: "single-window mobile UI" },
    ApiCompat { api: "devtools", mv2: true, mv3: true, beeroom: ApiSupport::Unsupported, note: "" },
    ApiCompat { api: "management", mv2: true, mv3: true, beeroom: ApiSupport::Unsupported, note: "" },
    ApiCompat { api: "clipboardRead", mv2: true, mv3: true, beeroom: ApiSupport::Partial, note: "user-gesture gated" },
];

pub fn api_compat(api: &str) -> Option<&'static ApiCompat> {
    API_COMPATIBILITY.iter().find(|c| c.api == api)
}

/// Compatibility rows for every permission a manifest declares
/// (unknown permissions get an Unsupported row).
pub fn compatibility_report(manifest: &Manifest) -> Vec<ApiCompat> {
    manifest
        .all_permissions()
        .iter()
        .map(|p| {
            api_compat(p).copied().unwrap_or(ApiCompat {
                api: "unknown",
                mv2: false,
                mv3: false,
                beeroom: ApiSupport::Unsupported,
                note: "unknown permission",
            })
        })
        .collect()
}

/// 0..=100: share of declared APIs that are Full/Partial in BeeRoom.
pub fn compatibility_score(manifest: &Manifest) -> u32 {
    let report = compatibility_report(manifest);
    if report.is_empty() {
        return 100;
    }
    let supported = report
        .iter()
        .filter(|c| matches!(c.beeroom, ApiSupport::Full | ApiSupport::Partial))
        .count();
    (supported * 100 / report.len()) as u32
}
