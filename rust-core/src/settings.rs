//! Settings: TOML subset parse/serialise + validation.
//! Supports `key = "string" | true/false | number` and `[section]` headers,
//! which is all BeeRoom config uses. Unknown keys are preserved on round-trip
//! via `extra` so importing a newer config never loses data.

use std::collections::BTreeMap;
use std::fmt;

pub use crate::search::SearchEngine;

/// Which browsing engine the user wants. User's mood, user's choice:
/// full Chromium when they want power/extensions, Light when they want
/// a small, low-RAM build without compiling Chromium.
/// HONEST LABEL: Light is NOT full Chromium — it uses a prebuilt /
/// system engine, so Chromium extensions, DevTools CDP and proxy-in-
/// engine do not apply there. The UI must say this plainly.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EngineMode {
    /// BeeRoom's own Chromium fork (needs the big VPS build).
    ChromiumFull,
    /// Without Chromium: prebuilt / system engine fallback (low RAM).
    Light,
}

impl EngineMode {
    pub fn as_str(&self) -> &'static str {
        match self {
            EngineMode::ChromiumFull => "chromium",
            EngineMode::Light => "light",
        }
    }
    pub fn label(&self) -> &'static str {
        match self {
            EngineMode::ChromiumFull => "Chromium (full)",
            EngineMode::Light => "Light / without Chromium",
        }
    }
    pub fn parse(s: &str) -> Result<Self, SettingsError> {
        match s.trim().to_ascii_lowercase().as_str() {
            "chromium" | "chromium_full" | "full" => Ok(EngineMode::ChromiumFull),
            "light" | "without_chromium" | "prebuilt" | "system" => Ok(EngineMode::Light),
            other => Err(SettingsError(format!("unknown engine_mode: {other}"))),
        }
    }
    pub fn is_full_chromium(&self) -> bool {
        matches!(self, EngineMode::ChromiumFull)
    }
    /// Features that only exist in full Chromium mode.
    pub fn supports_extensions(&self) -> bool { self.is_full_chromium() }
    pub fn supports_devtools_cdp(&self) -> bool { self.is_full_chromium() }
}

#[derive(Debug, Clone, PartialEq)]
pub struct Settings {
    pub theme: String,        // "amoled" | "dark" | "light"
    pub accent: String,       // "#RRGGBB"
    pub search_engine: String,
    pub search_template: String,
    /// User's own SearXNG instance base URL ("" = public default).
    pub searxng_instance: String,
    /// Chromium (full) vs Light / without Chromium. User choice.
    pub engine_mode: EngineMode,
    pub homepage: String,
    pub desktop_mode: bool,
    pub text_scale: f64,      // 0.5..=2.0
    pub toolbar_bottom: bool,
    pub blur_intensity: u8,   // 0..=100
    /// UI surface opacity percent (100 = opaque).
    pub transparency: u8,     // 0..=100
    /// Wallpaper path/URL, empty = none.
    pub wallpaper: String,
    /// "bottom" | "top" | "hidden" (kept in sync with toolbar_bottom).
    pub toolbar_placement: String,
    /// True-black AMOLED surfaces (only meaningful with dark/amoled).
    pub amoled_black: bool,
    pub custom_search_engines: Vec<SearchEngine>,
    pub extra: BTreeMap<String, String>,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            theme: "amoled".into(),
            accent: "#FFFFFF".into(),
            search_engine: "duckduckgo".into(),
            search_template: "https://duckduckgo.com/?q={query}".into(),
            searxng_instance: String::new(),
            engine_mode: EngineMode::ChromiumFull,
            homepage: "about:home".into(),
            desktop_mode: false,
            text_scale: 1.0,
            toolbar_bottom: true,
            blur_intensity: 40,
            transparency: 100,
            wallpaper: String::new(),
            toolbar_placement: "bottom".into(),
            amoled_black: true,
            custom_search_engines: Vec::new(),
            extra: BTreeMap::new(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SettingsError(pub String);
impl fmt::Display for SettingsError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "settings: {}", self.0)
    }
}
impl std::error::Error for SettingsError {}

fn unquote(v: &str) -> String {
    let v = v.trim();
    if v.len() >= 2 && v.starts_with('"') && v.ends_with('"') {
        v[1..v.len() - 1].replace("\\\"", "\"").replace("\\\\", "\\")
    } else {
        v.to_string()
    }
}

impl Settings {
    pub fn from_toml(text: &str) -> Result<Self, SettingsError> {
        let mut s = Settings::default();
        let mut section = String::new();
        for (lineno, raw) in text.lines().enumerate() {
            let line = raw.trim();
            if line.is_empty() || line.starts_with('#') {
                continue;
            }
            if line.starts_with('[') && line.ends_with(']') {
                section = line[1..line.len() - 1].trim().to_string();
                continue;
            }
            let (key, value) = line.split_once('=').ok_or_else(|| {
                SettingsError(format!("line {}: expected key = value", lineno + 1))
            })?;
            let key = key.trim();
            let value = value.trim();
            let full = if section.is_empty() {
                key.to_string()
            } else {
                format!("{section}.{key}")
            };
            match full.as_str() {
                "appearance.theme" | "theme" => s.theme = unquote(value),
                "appearance.accent" | "accent" => s.accent = unquote(value),
                "browser.search_engine" => s.search_engine = unquote(value),
                "browser.search_template" => s.search_template = unquote(value),
                "browser.searxng_instance" => s.searxng_instance = unquote(value),
                "browser.engine_mode" => {
                    s.engine_mode = EngineMode::parse(&unquote(value))?
                }
                "browser.homepage" => s.homepage = unquote(value),
                "browser.desktop_mode" => s.desktop_mode = value == "true",
                "browser.text_scale" => {
                    s.text_scale = value
                        .parse()
                        .map_err(|_| SettingsError(format!("line {}: bad text_scale", lineno + 1)))?
                }
                "appearance.toolbar_bottom" => s.toolbar_bottom = value == "true",
                "appearance.blur_intensity" => {
                    s.blur_intensity = value.parse().map_err(|_| {
                        SettingsError(format!("line {}: bad blur_intensity", lineno + 1))
                    })?
                }
                "appearance.transparency" => {
                    s.transparency = value.parse().map_err(|_| {
                        SettingsError(format!("line {}: bad transparency", lineno + 1))
                    })?
                }
                "appearance.wallpaper" => s.wallpaper = unquote(value),
                "appearance.toolbar_placement" => s.toolbar_placement = unquote(value),
                "appearance.amoled_black" => s.amoled_black = value == "true",
                _ if full.starts_with("browser.custom_search_engine_") => {
                    // "name|keyword|template"
                    let raw = unquote(value);
                    let parts: Vec<&str> = raw.splitn(3, '|').collect();
                    if parts.len() != 3 {
                        return Err(SettingsError(format!(
                            "line {}: custom search engine must be name|keyword|template",
                            lineno + 1
                        )));
                    }
                    let engine = SearchEngine::new(parts[0], parts[1], parts[2])
                        .map_err(SettingsError)?;
                    s.custom_search_engines.push(engine);
                }
                _ => {
                    s.extra.insert(full, unquote(value));
                }
            }
        }
        // toolbar_placement supersedes the legacy toolbar_bottom bool.
        if text.contains("toolbar_placement") {
            s.toolbar_bottom = s.toolbar_placement == "bottom";
        } else {
            s.toolbar_placement = if s.toolbar_bottom { "bottom" } else { "top" }.into();
        }
        s.validate()?;
        Ok(s)
    }

    pub fn validate(&self) -> Result<(), SettingsError> {
        if !matches!(self.theme.as_str(), "amoled" | "dark" | "light") {
            return Err(SettingsError(format!("unknown theme: {}", self.theme)));
        }
        let a = &self.accent;
        if a.len() != 7 || !a.starts_with('#') || !a[1..].chars().all(|c| c.is_ascii_hexdigit()) {
            return Err(SettingsError(format!("accent must be #RRGGBB: {a}")));
        }
        if !self.searxng_instance.is_empty()
            && !(self.searxng_instance.starts_with("https://")
                || self.searxng_instance.starts_with("http://"))
        {
            return Err(SettingsError(
                "searxng_instance must be an http(s) URL".into(),
            ));
        }
        if !self.search_template.contains("{query}") {
            return Err(SettingsError("search_template must contain {query}".into()));
        }
        if !(0.5..=2.0).contains(&self.text_scale) {
            return Err(SettingsError("text_scale out of range 0.5..=2.0".into()));
        }
        if self.blur_intensity > 100 {
            return Err(SettingsError("blur_intensity out of range 0..=100".into()));
        }
        if self.transparency > 100 {
            return Err(SettingsError("transparency out of range 0..=100".into()));
        }
        if !matches!(self.toolbar_placement.as_str(), "bottom" | "top" | "hidden") {
            return Err(SettingsError(format!(
                "unknown toolbar_placement: {}",
                self.toolbar_placement
            )));
        }
        if !self.wallpaper.is_empty()
            && !(self.wallpaper.starts_with("https://")
                || self.wallpaper.starts_with("file://")
                || self.wallpaper.starts_with('/'))
        {
            return Err(SettingsError(
                "wallpaper must be an https/file URL or absolute path".into(),
            ));
        }
        if !(self.homepage.starts_with("about:")
            || self.homepage.starts_with("https://")
            || self.homepage.starts_with("http://"))
        {
            return Err(SettingsError(format!("bad homepage: {}", self.homepage)));
        }
        for engine in &self.custom_search_engines {
            engine.validate().map_err(SettingsError)?;
        }
        let mut keywords: Vec<&str> =
            self.custom_search_engines.iter().map(|e| e.keyword.as_str()).collect();
        keywords.sort_unstable();
        if keywords.windows(2).any(|w| w[0] == w[1]) {
            return Err(SettingsError("duplicate custom search engine keyword".into()));
        }
        Ok(())
    }

    pub fn to_toml(&self) -> String {
        let mut out = format!(
            "[appearance]\ntheme = \"{}\"\naccent = \"{}\"\ntoolbar_bottom = {}\n\
             blur_intensity = {}\ntransparency = {}\nwallpaper = \"{}\"\n\
             toolbar_placement = \"{}\"\namoled_black = {}\n\n\
             [browser]\nsearch_engine = \"{}\"\nsearch_template = \"{}\"\n\
             searxng_instance = \"{}\"\nengine_mode = \"{}\"\n\
             homepage = \"{}\"\ndesktop_mode = {}\ntext_scale = {}\n",
            self.theme,
            self.accent,
            self.toolbar_bottom,
            self.blur_intensity,
            self.transparency,
            self.wallpaper,
            self.toolbar_placement,
            self.amoled_black,
            self.search_engine,
            self.search_template,
            self.searxng_instance,
            self.engine_mode.as_str(),
            self.homepage,
            self.desktop_mode,
            self.text_scale,
        );
        for (i, e) in self.custom_search_engines.iter().enumerate() {
            out.push_str(&format!(
                "custom_search_engine_{} = \"{}|{}|{}\"\n",
                i + 1,
                e.name,
                e.keyword,
                e.template
            ));
        }
        if !self.extra.is_empty() {
            out.push_str("\n[extra]\n");
            for (k, v) in &self.extra {
                out.push_str(&format!("\"{k}\" = \"{v}\"\n"));
            }
        }
        out
    }

}

/// Appearance slice of Settings, for the theme editor UI.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ThemeConfig {
    pub theme: String,
    pub accent: String,
    pub amoled_black: bool,
    pub blur_intensity: u8,
    pub transparency: u8,
    pub wallpaper: String,
    pub toolbar_placement: String,
}

impl Settings {
    pub fn theme_config(&self) -> ThemeConfig {
        ThemeConfig {
            theme: self.theme.clone(),
            accent: self.accent.clone(),
            amoled_black: self.amoled_black,
            blur_intensity: self.blur_intensity,
            transparency: self.transparency,
            wallpaper: self.wallpaper.clone(),
            toolbar_placement: self.toolbar_placement.clone(),
        }
    }

    pub fn apply_theme_config(&mut self, theme: &ThemeConfig) -> Result<(), SettingsError> {
        let backup = self.clone();
        self.theme = theme.theme.clone();
        self.accent = theme.accent.clone();
        self.amoled_black = theme.amoled_black;
        self.blur_intensity = theme.blur_intensity;
        self.transparency = theme.transparency;
        self.wallpaper = theme.wallpaper.clone();
        self.toolbar_placement = theme.toolbar_placement.clone();
        self.toolbar_bottom = self.toolbar_placement == "bottom";
        if let Err(e) = self.validate() {
            *self = backup; // never leave settings half-applied
            return Err(e);
        }
        Ok(())
    }

    /// Built-in + custom engines.
    pub fn all_search_engines(&self) -> Vec<SearchEngine> {
        let mut engines = crate::search::builtin_search_engines();
        if !self.searxng_instance.is_empty() {
            let base = self.searxng_instance.trim_end_matches('/');
            for e in engines.iter_mut().filter(|e| e.name == "searxng") {
                e.template = format!("{base}/search?q={{query}}");
            }
        }
        engines.extend(self.custom_search_engines.iter().cloned());
        engines
    }

    pub fn add_custom_search_engine(&mut self, engine: SearchEngine) -> Result<(), SettingsError> {
        engine.validate().map_err(SettingsError)?;
        if self.all_search_engines().iter().any(|e| e.keyword == engine.keyword) {
            return Err(SettingsError(format!(
                "search keyword already in use: {}",
                engine.keyword
            )));
        }
        self.custom_search_engines.push(engine);
        Ok(())
    }

    pub fn remove_custom_search_engine(&mut self, keyword: &str) -> bool {
        let before = self.custom_search_engines.len();
        self.custom_search_engines.retain(|e| e.keyword != keyword);
        self.custom_search_engines.len() != before
    }

    /// Select an engine by name or keyword (built-in or custom);
    /// updates search_engine + search_template together.
    pub fn set_search_engine(&mut self, name_or_keyword: &str) -> Result<(), SettingsError> {
        let needle = name_or_keyword.trim().to_ascii_lowercase();
        let engine = self
            .all_search_engines()
            .into_iter()
            .find(|e| e.name == needle || e.keyword == needle)
            .ok_or_else(|| SettingsError(format!("unknown search engine: {name_or_keyword}")))?;
        self.search_engine = engine.name;
        self.search_template = engine.template;
        Ok(())
    }

    /// Set (or clear, with "") the user's own SearXNG instance.
    /// If SearXNG is the selected engine, its template updates too.
    pub fn set_searxng_instance(&mut self, instance: &str) -> Result<(), SettingsError> {
        let instance = instance.trim().trim_end_matches('/').to_string();
        if !instance.is_empty()
            && !(instance.starts_with("https://") || instance.starts_with("http://"))
        {
            return Err(SettingsError(
                "searxng_instance must be an http(s) URL".into(),
            ));
        }
        self.searxng_instance = instance;
        if self.search_engine == "searxng" {
            self.set_search_engine("searxng")?;
        }
        Ok(())
    }

    /// Switch engine mode. Light = without Chromium (prebuilt/system
    /// engine, honestly labeled — not full Chromium).
    pub fn set_engine_mode(&mut self, mode: EngineMode) {
        self.engine_mode = mode;
    }

    pub fn export_toml(&self) -> String {
        self.to_toml()
    }

    pub fn import_toml(text: &str) -> Result<Self, SettingsError> {
        Self::from_toml(text)
    }
}

// ---- Backup / restore bundle manifest ----

/// FNV-1a 64-bit checksum, hex. Integrity check, not a security MAC.
pub fn checksum_hex(content: &str) -> String {
    let mut hash: u64 = 0xcbf2_9ce4_8422_2325;
    for b in content.bytes() {
        hash ^= u64::from(b);
        hash = hash.wrapping_mul(0x0000_0100_0000_01b3);
    }
    format!("{hash:016x}")
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BackupEntry {
    pub name: String,
    pub size_bytes: usize,
    pub checksum: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BackupManifest {
    pub version: u32,
    pub created_at: i64,
    pub entries: Vec<BackupEntry>,
}

pub const BACKUP_FORMAT_VERSION: u32 = 1;

impl BackupManifest {
    /// Build a manifest over (name, content) files. Callers include
    /// settings.toml plus bookmarks/history/proxy exports as desired.
    pub fn build(created_at: i64, files: &[(&str, &str)]) -> Self {
        Self {
            version: BACKUP_FORMAT_VERSION,
            created_at,
            entries: files
                .iter()
                .map(|(name, content)| BackupEntry {
                    name: name.to_string(),
                    size_bytes: content.len(),
                    checksum: checksum_hex(content),
                })
                .collect(),
        }
    }

    pub fn serialize(&self) -> String {
        let mut out = format!(
            "beeroom-backup v{}\ncreated_at={}\n",
            self.version, self.created_at
        );
        for e in &self.entries {
            out.push_str(&format!("{}\t{}\t{}\n", e.name, e.size_bytes, e.checksum));
        }
        out
    }

    pub fn parse(text: &str) -> Result<Self, SettingsError> {
        let mut lines = text.lines();
        let header = lines.next().ok_or_else(|| SettingsError("backup: empty".into()))?;
        let version: u32 = header
            .strip_prefix("beeroom-backup v")
            .and_then(|v| v.trim().parse().ok())
            .ok_or_else(|| SettingsError(format!("backup: bad header: {header}")))?;
        if version > BACKUP_FORMAT_VERSION {
            return Err(SettingsError(format!("backup: unsupported version {version}")));
        }
        let mut manifest = BackupManifest { version, created_at: 0, entries: Vec::new() };
        for line in lines {
            if line.is_empty() {
                continue;
            }
            if let Some(v) = line.strip_prefix("created_at=") {
                manifest.created_at =
                    v.parse().map_err(|_| SettingsError("backup: bad created_at".into()))?;
                continue;
            }
            let parts: Vec<&str> = line.split('\t').collect();
            if parts.len() != 3 {
                return Err(SettingsError(format!("backup: bad entry line: {line}")));
            }
            manifest.entries.push(BackupEntry {
                name: parts[0].to_string(),
                size_bytes: parts[1]
                    .parse()
                    .map_err(|_| SettingsError("backup: bad size".into()))?,
                checksum: parts[2].to_string(),
            });
        }
        Ok(manifest)
    }

    /// Verify supplied files against the manifest. Returns problems
    /// (missing / size / checksum mismatch); empty = restore is safe.
    pub fn verify(&self, files: &[(&str, &str)]) -> Vec<String> {
        let mut problems = Vec::new();
        for entry in &self.entries {
            match files.iter().find(|(name, _)| *name == entry.name) {
                None => problems.push(format!("missing: {}", entry.name)),
                Some((_, content)) => {
                    if content.len() != entry.size_bytes {
                        problems.push(format!("size mismatch: {}", entry.name));
                    } else if checksum_hex(content) != entry.checksum {
                        problems.push(format!("checksum mismatch: {}", entry.name));
                    }
                }
            }
        }
        problems
    }
}

impl Settings {
    /// Convenience: manifest for a bundle containing these settings
    /// plus caller-supplied extra files.
    pub fn backup_manifest(&self, created_at: i64, extra: &[(&str, &str)]) -> BackupManifest {
        let toml = self.to_toml();
        let mut files: Vec<(&str, &str)> = vec![("settings.toml", toml.as_str())];
        files.extend_from_slice(extra);
        BackupManifest::build(created_at, &files)
    }
}
