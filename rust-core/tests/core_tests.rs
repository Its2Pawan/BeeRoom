use beeroom_core::downloads::{filename_from_url, Download, DownloadState};
use beeroom_core::extensions::{Manifest, Risk};
use beeroom_core::jni::handle_command;
use beeroom_core::privacy::ClearDataPlan;
use beeroom_core::proxy::{import_list, ProxyProfile, ProxyScheme};
use beeroom_core::security::{devtools_bind_allowed, redact};
use beeroom_core::settings::Settings;
use beeroom_core::tabs::{omnibox_target, TabManager};

#[test]
fn proxy_parse_and_redact() {
    let p = ProxyProfile::parse_url("a", "socks5://user:secret@proxy.example:1080").unwrap();
    assert_eq!(p.scheme, ProxyScheme::Socks5);
    assert_eq!(p.port, 1080);
    assert_eq!(p.redacted_url(), "socks5://user:***@proxy.example:1080");
    assert!(!format!("{p:?}").contains("secret"));
    assert_eq!(p.chromium_proxy_server(), "socks5://proxy.example:1080");
    assert!(ProxyProfile::parse_url("a", "ftp://h:21").is_err());
    assert!(ProxyProfile::parse_url("a", "http://h:0").is_err());
}

#[test]
fn proxy_import_reports_errors() {
    let (ok, errs) = import_list("# comment\nhttp://a:8080\nnonsense\nsocks5://b:1080\n");
    assert_eq!(ok.len(), 2);
    assert_eq!(errs.len(), 1);
    assert_eq!(errs[0].0, 3);
}

#[test]
fn tabs_private_never_restored_or_snapshotted() {
    let mut t = TabManager::new();
    let a = t.open("https://example.com", false);
    let b = t.open("https://secret.example", true);
    assert!(!t.snapshot().contains("secret"));
    t.close(b);
    assert_eq!(t.restore_closed(), None);
    t.close(a);
    assert_eq!(t.restore_closed(), Some(a));
}

#[test]
fn omnibox_url_vs_search() {
    let tpl = "https://duckduckgo.com/?q={query}";
    assert_eq!(omnibox_target("example.com", tpl), "https://example.com");
    assert_eq!(
        omnibox_target("hello world", tpl),
        "https://duckduckgo.com/?q=hello%20world"
    );
    assert_eq!(omnibox_target("https://x.dev/a", tpl), "https://x.dev/a");
}

#[test]
fn settings_round_trip_and_validation() {
    let text = "[appearance]\ntheme = \"light\"\naccent = \"#87CEEB\"\n[browser]\ndesktop_mode = true\ntext_scale = 1.25\n";
    let s = Settings::from_toml(text).unwrap();
    assert_eq!(s.theme, "light");
    assert!(s.desktop_mode);
    let s2 = Settings::from_toml(&s.to_toml()).unwrap();
    assert_eq!(s2.theme, "light");
    assert!(Settings::from_toml("[appearance]\ntheme = \"neon\"\n").is_err());
    assert!(Settings::from_toml("[appearance]\naccent = \"blue\"\n").is_err());
}

#[test]
fn extension_risk_and_unsupported() {
    let m = Manifest::parse(
        r#"{"name":"X","version":"2","manifest_version":3,
            "permissions":["storage","debugger"],"host_permissions":["<all_urls>"]}"#,
    )
    .unwrap();
    assert_eq!(m.risk(), Risk::Critical);
    assert_eq!(m.unsupported_apis(), vec!["debugger"]);
    let safe = Manifest::parse(r#"{"name":"Y","permissions":["storage"]}"#).unwrap();
    assert_eq!(safe.risk(), Risk::Low);
}

#[test]
fn downloads_state_machine() {
    let mut d = Download::new(1, "https://x.dev/file.zip?dl=1", "file.zip");
    d.on_bytes(50, Some(100));
    assert_eq!(d.state, DownloadState::Active);
    assert_eq!(d.progress(), Some(0.5));
    assert!(d.pause());
    assert!(d.resume());
    d.on_bytes(100, Some(100));
    assert_eq!(d.state, DownloadState::Completed);
    assert_eq!(filename_from_url("https://x.dev/a/b c.pdf"), "b_c.pdf");
}

#[test]
fn privacy_and_security_helpers() {
    assert!(ClearDataPlan::everything().describe().contains("cookies"));
    assert!(ClearDataPlan::default().is_empty());
    assert!(devtools_bind_allowed("127.0.0.1"));
    assert!(!devtools_bind_allowed("0.0.0.0"));
    assert_eq!(
        redact("GET socks5://u:p@h:1080 password=hunter2"),
        "GET socks5://u:***@h:1080 password=***"
    );
}

#[test]
fn jni_command_handler() {
    assert!(handle_command("version").contains("version"));
    assert!(handle_command("omnibox example.com").contains("https://example.com"));
    assert!(handle_command("nope").contains("error"));
}
