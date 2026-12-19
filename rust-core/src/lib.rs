//! BeeRoom core: application logic for the Chromium Android browser.
//!
//! The Chromium engine (C++, fork) renders pages; this crate owns policy
//! and state: tabs, proxy profiles, settings, privacy defaults, downloads
//! metadata and extension permission policy. Kotlin/Compose UI talks to it
//! over a small JNI boundary (see `jni`).

pub mod bookmarks;
pub mod browser;
pub mod downloads;
pub mod extensions;
pub mod history;
pub mod jni;
pub mod privacy;
pub mod proxy;
pub mod search;
pub mod security;
pub mod session;
pub mod settings;
pub mod storage;
pub mod tabs;

pub const VERSION: &str = env!("CARGO_PKG_VERSION");

/// Minimal JSON string escaping for the JNI boundary (no serde by design).
pub fn json_escape(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 2);
    for c in s.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out
}
