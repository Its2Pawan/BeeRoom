//! JNI boundary (Phase 3 linking; signatures fixed now).
//!
//! Design: string-in / JSON-out commands so the surface stays tiny and
//! the same logic is testable on desktop. Kotlin side:
//! `com.beeroom.browser.core.RustBridge`.
//!
//! The `extern "C"` exports below use raw pointers instead of the `jni`
//! crate to keep the core dependency-free; Phase 3 may swap in the `jni`
//! crate behind the same Kotlin API. They are only compiled for Android
//! targets, where the symbols are picked up by the APK.

use crate::json_escape;
use crate::settings::Settings;

/// Pure-Rust command handler (unit-testable without a JVM).
/// Commands: `version`, `settings.default`, `omnibox <text>`.
pub fn handle_command(cmd: &str) -> String {
    if cmd == "version" {
        return format!("{{\"version\":\"{}\"}}", crate::VERSION);
    }
    if cmd == "settings.default" {
        let s = Settings::default();
        return format!(
            "{{\"theme\":\"{}\",\"accent\":\"{}\",\"search_engine\":\"{}\"}}",
            json_escape(&s.theme),
            json_escape(&s.accent),
            json_escape(&s.search_engine)
        );
    }
    if let Some(text) = cmd.strip_prefix("omnibox ") {
        let s = Settings::default();
        let url = crate::tabs::omnibox_target(text, &s.search_template);
        return format!("{{\"url\":\"{}\"}}", json_escape(&url));
    }
    "{\"error\":\"unknown command\"}".to_string()
}

#[cfg(target_os = "android")]
mod android_exports {
    use std::ffi::{CStr, CString};
    use std::os::raw::{c_char, c_void};

    /// Java_com_beeroom_browser_core_RustBridge_nativeCommand
    /// Simplified signature; Phase 3 replaces with proper JNIEnv handling.
    #[no_mangle]
    pub extern "C" fn beeroom_handle_command(input: *const c_char) -> *mut c_char {
        if input.is_null() {
            return std::ptr::null_mut();
        }
        let cmd = unsafe { CStr::from_ptr(input) }.to_string_lossy();
        let out = super::handle_command(&cmd);
        CString::new(out)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut())
    }

    #[no_mangle]
    pub extern "C" fn beeroom_free_string(ptr: *mut c_char) {
        if !ptr.is_null() {
            unsafe {
                let _ = CString::from_raw(ptr);
            }
        }
    }

    // Keep c_void referenced for future JNIEnv-typed exports.
    #[allow(dead_code)]
    fn _env_marker(_: *mut c_void) {}
}
