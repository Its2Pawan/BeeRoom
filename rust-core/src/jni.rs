//! JNI boundary (Phase 3 linking; signatures fixed now).
//!
//! Design: string-in / JSON-out commands so the surface stays tiny and
//! the same logic is testable on desktop. Kotlin side:
//! `com.beeroom.browser.core.RustBridge`.
//!
//! Proper JNI export `Java_com_beeroom_browser_core_RustBridge_nativeCommand`
//! implemented std-only via the JNINativeInterface table (no `jni` crate),
//! compiled for Android targets and picked up by the APK when the .so
//! is built with cargo-ndk (docs/RUST-ANDROID.md).

use crate::json_escape;
use crate::settings::Settings;

/// Pure-Rust command handler (unit-testable without a JVM).
/// Commands: `version`, `settings.default`, `omnibox <text>`.
pub fn handle_command(cmd: &str) -> String {
    if cmd == "version" {
        return format!("{{\"version\":\"{}\"}}", crate::VERSION);
    }
    if cmd == "settings.default" || cmd == "settings.get" {
        let s = Settings::default();
        return format!(
            "{{\"theme\":\"{}\",\"accent\":\"{}\",\"search_engine\":\"{}\",\"engine_mode\":\"{}\"}}",
            json_escape(&s.theme),
            json_escape(&s.accent),
            json_escape(&s.search_engine),
            s.engine_mode.as_str()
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

    type JNIEnv = *mut *const *mut c_void;
    type JClass = *mut c_void;
    type JString = *mut c_void;

    // JNINativeInterface indices (stable JNI spec layout):
    // NewStringUTF = 167, GetStringUTFChars = 169,
    // ReleaseStringUTFChars = 170.
    unsafe fn jni_fn(env: JNIEnv, index: usize) -> *mut c_void {
        let table = *env;
        *table.add(index)
    }

    /// Kotlin: `RustBridge.nativeCommand(command: String): String`
    /// (@JvmStatic in object RustBridge). Std-only JNI: no `jni` crate.
    #[no_mangle]
    pub extern "C" fn Java_com_beeroom_browser_core_RustBridge_nativeCommand(
        env: JNIEnv,
        _class: JClass,
        input: JString,
    ) -> JString {
        unsafe {
            if env.is_null() || input.is_null() {
                return std::ptr::null_mut();
            }
            let get_chars: extern "C" fn(JNIEnv, JString, *mut u8) -> *const c_char =
                std::mem::transmute(jni_fn(env, 169));
            let release_chars: extern "C" fn(JNIEnv, JString, *const c_char) =
                std::mem::transmute(jni_fn(env, 170));
            let new_string: extern "C" fn(JNIEnv, *const c_char) -> JString =
                std::mem::transmute(jni_fn(env, 167));

            let chars = get_chars(env, input, std::ptr::null_mut());
            if chars.is_null() {
                return std::ptr::null_mut();
            }
            let cmd = CStr::from_ptr(chars).to_string_lossy().into_owned();
            release_chars(env, input, chars);

            let out = super::handle_command(&cmd);
            match CString::new(out) {
                Ok(c) => new_string(env, c.as_ptr()),
                Err(_) => std::ptr::null_mut(),
            }
        }
    }

    /// Plain C entry (desktop tests / future FFI users).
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
}
