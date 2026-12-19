//! Engine mode (Chromium full vs Light/without Chromium) + search
//! engine choices (DuckDuckGo default, Brave, Mojeek, SearXNG custom
//! instance, Google/Bing optional).

use beeroom_core::search::builtin_search_engines;
use beeroom_core::settings::{EngineMode, Settings};

#[test]
fn default_search_is_duckduckgo_and_engine_is_light() {
    let s = Settings::default();
    assert_eq!(s.search_engine, "duckduckgo");
    assert_eq!(s.engine_mode, EngineMode::Light); // browsing works on first open
    assert!(!s.engine_mode.is_full_chromium()); // light is honestly not Chromium
}

#[test]
fn builtin_engines_include_privacy_and_optional_choices() {
    let names: Vec<String> = builtin_search_engines().iter().map(|e| e.name.clone()).collect();
    for want in ["duckduckgo", "brave", "mojeek", "searxng", "google", "bing"] {
        assert!(names.iter().any(|n| n == want), "missing {want}");
    }
    // Privacy/independent engines listed before Google/Bing.
    let pos = |n: &str| names.iter().position(|x| x == n).unwrap();
    assert!(pos("duckduckgo") < pos("google"));
    assert!(pos("searxng") < pos("bing"));
}

#[test]
fn user_can_pick_google_or_bing_if_they_want() {
    let mut s = Settings::default();
    s.set_search_engine("google").unwrap();
    assert!(s.search_template.contains("google.com"));
    s.set_search_engine("b").unwrap(); // Bing keyword
    assert_eq!(s.search_engine, "bing");
}

#[test]
fn searxng_custom_instance_updates_template() {
    let mut s = Settings::default();
    s.set_searxng_instance("https://search.example.com/").unwrap();
    s.set_search_engine("searxng").unwrap();
    assert_eq!(s.search_template, "https://search.example.com/search?q={query}");
    // Changing instance while selected updates live.
    s.set_searxng_instance("https://searx.mine.in").unwrap();
    assert_eq!(s.search_template, "https://searx.mine.in/search?q={query}");
    assert!(s.set_searxng_instance("not-a-url").is_err());
}

#[test]
fn engine_mode_light_is_honestly_not_chromium() {
    let mut s = Settings::default();
    s.set_engine_mode(EngineMode::Light);
    assert!(!s.engine_mode.is_full_chromium());
    assert!(!s.engine_mode.supports_extensions());
    assert!(!s.engine_mode.supports_devtools_cdp());
    assert_eq!(s.engine_mode.label(), "Light / without Chromium");
    assert_eq!(EngineMode::parse("light").unwrap(), EngineMode::Light);
    assert_eq!(EngineMode::parse("chromium").unwrap(), EngineMode::ChromiumFull);
    assert!(EngineMode::parse("webview-pretend").is_err());
}

#[test]
fn engine_and_search_choices_round_trip_toml() {
    let mut s = Settings::default();
    s.set_engine_mode(EngineMode::Light);
    s.set_searxng_instance("https://search.example.com").unwrap();
    s.set_search_engine("mojeek").unwrap();
    let back = Settings::from_toml(&s.to_toml()).unwrap();
    assert_eq!(back.engine_mode, EngineMode::Light);
    assert_eq!(back.searxng_instance, "https://search.example.com");
    assert_eq!(back.search_engine, "mojeek");
}
