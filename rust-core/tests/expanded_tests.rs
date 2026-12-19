//! Tests for the expanded core modules (bookmarks, history, downloads
//! manager, proxy manager, extensions manager, settings extras,
//! privacy extras, session, search).

use beeroom_core::bookmarks::BookmarkTree;
use beeroom_core::downloads::{
    duplicate_name, eta_seconds, format_eta, format_speed, sanitize_filename, DownloadManager,
    DownloadState,
};
use beeroom_core::extensions::{
    api_compat, compare_versions, compatibility_score, validate_unpacked, ApiSupport,
    ExtensionManager, Manifest, PermissionState,
};
use beeroom_core::history::{host_of, History};
use beeroom_core::privacy::{
    ClearDataPlan, CookieControls, Permission, PrivacyPolicy, SitePermissionStore, TimeRange,
    TrackingProtectionLevel,
};
use beeroom_core::proxy::{
    host_matches_pattern, validate_pac_url, ProxyManager, ProxyProfile, ProxyTestResult,
};
use beeroom_core::search::{
    build_search_url, builtin_search_engine, classify, keyword_search, resolve, OmniboxKind,
    SearchEngine,
};
use beeroom_core::session::{RecentlyClosed, SessionSnapshot};
use beeroom_core::settings::{BackupManifest, SearchEngine as SettingsEngine, Settings};
use beeroom_core::tabs::TabManager;

const NOW: i64 = 1_700_000_000;

// ---------- bookmarks ----------

#[test]
fn bookmarks_folder_tree_add_search_remove() {
    let mut tree = BookmarkTree::new();
    let dev = tree.ensure_folder_path("Dev/Rust", NOW);
    let id = tree
        .add_bookmark(dev, "Rust Book", "https://doc.rust-lang.org/book/", NOW)
        .unwrap();
    tree.add_bookmark(0, "Example", "https://example.com", NOW);
    assert_eq!(tree.count(), 2);
    assert!(tree.is_bookmarked("https://example.com"));
    let hits = tree.search("rust");
    assert_eq!(hits.len(), 1);
    assert_eq!(hits[0].3, "Dev/Rust");
    // Duplicate URL in same folder returns existing id, no growth.
    assert_eq!(
        tree.add_bookmark(dev, "Again", "https://doc.rust-lang.org/book/", NOW),
        Some(id)
    );
    assert_eq!(tree.count(), 2);
    assert!(tree.remove(id));
    assert_eq!(tree.count(), 1);
    assert!(!tree.remove(0)); // root is undeletable
}

#[test]
fn bookmarks_move_and_cycle_guard() {
    let mut tree = BookmarkTree::new();
    let a = tree.add_folder(0, "A", NOW).unwrap();
    let b = tree.add_folder(a, "B", NOW).unwrap();
    assert!(!tree.move_to(a, b)); // cycle
    let bm = tree.add_bookmark(0, "X", "https://x.dev", NOW).unwrap();
    assert!(tree.move_to(bm, b));
    assert_eq!(tree.flatten()[0].3, "A/B");
    assert!(tree.rename(b, "Bee"));
    assert_eq!(tree.flatten()[0].3, "A/Bee");
}

#[test]
fn bookmarks_netscape_round_trip() {
    let mut tree = BookmarkTree::new();
    let dev = tree.ensure_folder_path("Dev", NOW);
    tree.add_bookmark(dev, "A & B <Test>", "https://example.com/?a=1&b=2", NOW);
    tree.add_bookmark(0, "Root BM", "https://root.example", NOW);
    let html = tree.export_netscape_html();
    assert!(html.contains("NETSCAPE-Bookmark-file-1"));
    let mut imported = BookmarkTree::new();
    assert_eq!(imported.import_netscape_html(&html, NOW), 2);
    assert_eq!(imported.count(), 2);
    let hits = imported.search("A & B");
    assert_eq!(hits.len(), 1);
    assert_eq!(hits[0].3, "Dev");
}

#[test]
fn bookmarks_import_foreign_netscape() {
    let html = r#"<!DOCTYPE NETSCAPE-Bookmark-file-1>
<DL><p>
    <DT><H3>News</H3>
    <DL><p>
        <DT><A HREF="https://news.example">News Site</A>
    </DL><p>
    <DT><A HREF="https://top.example">Top</A>
</DL><p>"#;
    let mut tree = BookmarkTree::new();
    assert_eq!(tree.import_netscape_html(html, NOW), 2);
    assert_eq!(tree.search("news site")[0].3, "News");
    assert_eq!(tree.search("top")[0].3, "");
}

#[test]
fn bookmarks_json_round_trip() {
    let mut tree = BookmarkTree::new();
    let folder = tree.ensure_folder_path("Dev/Rust", NOW);
    tree.add_bookmark(folder, "Cargo", "https://crates.io", NOW);
    let json = tree.export_json();
    let mut imported = BookmarkTree::new();
    assert_eq!(imported.import_json(&json, NOW), 1);
    assert_eq!(imported.flatten()[0].3, "Dev/Rust");
    assert_eq!(imported.flatten()[0].2, "https://crates.io");
}

// ---------- history ----------

#[test]
fn history_record_search_and_internal_pages_skipped() {
    let mut h = History::new();
    h.record("https://example.com", "Example Domain", NOW);
    h.record("about:home", "Home", NOW);
    h.record("https://rust-lang.org", "Rust", NOW + 10);
    assert_eq!(h.len(), 2);
    assert_eq!(h.search("example", NOW + 20).len(), 1);
    assert_eq!(h.search("RUST", NOW + 20)[0].url, "https://rust-lang.org");
    assert!(h.search("nope", NOW).is_empty());
}

#[test]
fn history_frecency_typed_and_recent_win() {
    let mut h = History::new();
    // Old, many visits.
    for i in 0..5 {
        h.record("https://old.example", "Old", NOW - 40 * 86_400 + i);
    }
    // Recent, typed.
    h.record_typed("https://new.example", "New", NOW, true);
    let entries = h.entries(NOW);
    assert_eq!(entries[0].url, "https://new.example");
    assert!(h.frecency("https://new.example", NOW) > h.frecency("https://old.example", NOW));
    assert_eq!(entries[1].visit_count, 5);
}

#[test]
fn history_top_sites_groups_by_host() {
    let mut h = History::new();
    h.record("https://www.example.com/a", "A", NOW);
    h.record("https://www.example.com/b", "B", NOW);
    h.record("https://other.example", "O", NOW);
    let top = h.top_sites(10, NOW);
    assert_eq!(top.len(), 2);
    assert_eq!(top[0].0, "www.example.com");
    assert_eq!(host_of("https://user@sub.example.com:8443/x"), "sub.example.com");
    assert_eq!(host_of("about:home"), "");
}

#[test]
fn history_clear_by_range_and_host() {
    let mut h = History::new();
    h.record("https://a.example", "A", NOW - 7200);
    h.record("https://b.example", "B", NOW - 60);
    h.record("https://a.example", "A2", NOW);
    assert_eq!(h.clear_since(NOW - 3600), 2); // last hour
    assert_eq!(h.len(), 1);
    h.record("https://a.example", "A", NOW);
    assert_eq!(h.clear_host("a.example"), 2);
    assert!(h.is_empty());
    h.record("https://c.example", "C", NOW);
    assert_eq!(h.clear_all(), 1);
}

// ---------- downloads ----------

#[test]
fn downloads_manager_queue_promotes_on_free_slot() {
    let mut mgr = DownloadManager::new(2);
    let a = mgr.enqueue("https://x.dev/a.zip", "a.zip", NOW);
    let b = mgr.enqueue("https://x.dev/b.zip", "b.zip", NOW);
    let c = mgr.enqueue("https://x.dev/c.zip", "c.zip", NOW);
    assert_eq!(mgr.active_count(), 2);
    assert_eq!(mgr.get(c).unwrap().state, DownloadState::Pending);
    assert!(mgr.pause(a));
    assert_eq!(mgr.get(c).unwrap().state, DownloadState::Active);
    assert!(mgr.cancel(b));
    assert_eq!(mgr.by_state(DownloadState::Cancelled).len(), 1);
    // Retry goes back through the queue.
    assert!(mgr.retry(b));
    assert_eq!(mgr.get(b).unwrap().retries, 1);
    assert!(mgr.remove(c));
    assert_eq!(mgr.list().len(), 2);
}

#[test]
fn downloads_speed_eta_and_formatting() {
    let mut mgr = DownloadManager::new(1);
    let id = mgr.enqueue("https://x.dev/big.iso", "big.iso", NOW);
    let d = mgr.get_mut(id).unwrap();
    d.on_bytes(500, Some(1500));
    d.update_speed(500, 1.0);
    assert_eq!(d.eta_seconds(), Some(2.0));
    assert_eq!(eta_seconds(100, 0.0), None);
    assert_eq!(format_speed(512.0), "512 B/s");
    assert_eq!(format_speed(1536.0), "1.5 KB/s");
    assert_eq!(format_eta(65.0), "1m 5s");
    assert_eq!(format_eta(3725.0), "1h 2m");
    assert_eq!(mgr.total_progress(), Some(500.0 / 1500.0));
}

#[test]
fn downloads_filename_sanitize_and_duplicates() {
    assert_eq!(sanitize_filename("../../etc/passwd"), "passwd");
    assert_eq!(sanitize_filename("a<b>:c\"d|e?f*.txt"), "a_b__c_d_e_f_.txt");
    assert_eq!(sanitize_filename("...hidden"), "hidden");
    assert_eq!(sanitize_filename("CON.txt"), "_CON.txt");
    assert_eq!(sanitize_filename(""), "download");
    let long = format!("{}.zip", "x".repeat(300));
    assert!(sanitize_filename(&long).chars().count() <= 200);
    assert!(sanitize_filename(&long).ends_with(".zip"));
    let existing = vec!["file.zip".to_string(), "file (1).zip".to_string()];
    assert_eq!(duplicate_name("file.zip", &existing), "file (2).zip");
    assert_eq!(duplicate_name("other.zip", &existing), "other.zip");
    // Manager de-duplicates on enqueue.
    let mut mgr = DownloadManager::new(3);
    mgr.enqueue("https://x.dev/a.zip", "a.zip", NOW);
    let second = mgr.enqueue("https://y.dev/a.zip", "a.zip", NOW);
    assert_eq!(mgr.get(second).unwrap().filename, "a (1).zip");
}

#[test]
fn downloads_retry_state_machine_guards() {
    let mut mgr = DownloadManager::new(1);
    let id = mgr.enqueue("https://x.dev/a", "a", NOW);
    assert!(!mgr.retry(id)); // active cannot retry
    mgr.get_mut(id).unwrap().fail("network");
    assert!(mgr.retry(id));
    mgr.get_mut(id).unwrap().on_bytes(10, Some(10));
    assert_eq!(mgr.get(id).unwrap().state, DownloadState::Completed);
    assert!(!mgr.cancel(id)); // terminal
    assert_eq!(mgr.clear_completed(), 1);
}

// ---------- proxy ----------

#[test]
fn proxy_manager_crud_and_default() {
    let mut mgr = ProxyManager::new();
    mgr.add(ProxyProfile::parse_url("home", "socks5://127.0.0.1:1080").unwrap()).unwrap();
    mgr.add(ProxyProfile::parse_url("work", "http://proxy.corp:8080").unwrap()).unwrap();
    assert!(mgr.add(ProxyProfile::parse_url("home", "http://h:1").unwrap()).is_err());
    assert_eq!(mgr.default_profile().unwrap().name, "home");
    assert!(mgr.set_default("work"));
    assert_eq!(mgr.default_profile().unwrap().name, "work");
    assert!(mgr.rename("work", "office").is_ok());
    assert!(mgr.get("office").is_some());
    assert!(mgr.set_enabled("office", false));
    // Disabled default falls back to another enabled profile.
    assert_eq!(mgr.default_profile().unwrap().name, "home");
    assert!(mgr.remove("office"));
    assert_eq!(mgr.list().len(), 1);
}

#[test]
fn proxy_assignment_and_bypass() {
    let mut mgr = ProxyManager::new();
    let mut home = ProxyProfile::parse_url("home", "socks5://127.0.0.1:1080").unwrap();
    home.bypass_list = vec!["*.local".into(), "localhost".into()];
    mgr.add(home).unwrap();
    mgr.add(ProxyProfile::parse_url("work", "http://proxy.corp:8080").unwrap()).unwrap();
    mgr.assign("*.corp.example", "work").unwrap();
    assert_eq!(mgr.profile_for_host("mail.corp.example").unwrap().name, "work");
    assert_eq!(mgr.profile_for_host("example.com").unwrap().name, "home");
    assert!(mgr.profile_for_host("printer.local").is_none()); // bypass -> direct
    assert!(host_matches_pattern("a.b.example.com", "*.example.com"));
    assert!(!host_matches_pattern("badexample.com", "*.example.com"));
    assert!(mgr.unassign("*.corp.example"));
}

#[test]
fn proxy_pac_validation() {
    assert!(validate_pac_url("https://example.com/proxy.pac").is_ok());
    assert!(validate_pac_url("http://127.0.0.1:8080/wpad.pac?v=2").is_ok());
    assert!(validate_pac_url("https://example.com/proxy.txt").is_err());
    assert!(validate_pac_url("ftp://example.com/proxy.pac").is_err());
    assert!(validate_pac_url("example.com/proxy.pac").is_err());
    let mut p = ProxyProfile::parse_url("pac", "http://h:8080").unwrap();
    p.set_pac_url(Some("https://example.com/proxy.pac")).unwrap();
    assert_eq!(
        p.chromium_pac_flag().as_deref(),
        Some("--proxy-pac-url=https://example.com/proxy.pac")
    );
}

#[test]
fn proxy_latency_history_stats() {
    let mut p = ProxyProfile::parse_url("home", "socks5://127.0.0.1:1080").unwrap();
    assert_eq!(p.avg_latency_ms(), None);
    p.record_test(ProxyTestResult::success(NOW, 100));
    p.record_test(ProxyTestResult::success(NOW + 1, 50));
    p.record_test(ProxyTestResult::failure(NOW + 2, "timeout"));
    assert_eq!(p.avg_latency_ms(), Some(75.0));
    assert_eq!(p.best_latency_ms(), Some(50));
    assert_eq!(p.last_latency_ms, Some(50));
    assert!((p.success_rate().unwrap() - 2.0 / 3.0).abs() < 1e-9);
}

#[test]
fn proxy_export_import_txt_and_json_redacts_password() {
    let mut mgr = ProxyManager::new();
    mgr.add(ProxyProfile::parse_url("home", "socks5://user:secret@127.0.0.1:1080").unwrap())
        .unwrap();
    let txt = mgr.export_txt(false);
    assert!(!txt.contains("secret"));
    assert!(mgr.export_txt(true).contains("secret"));
    let json = mgr.export_json(false);
    assert!(!json.contains("secret"));
    let mut imported = ProxyManager::new();
    let (added, errors) = imported.import_json(&json);
    assert_eq!(added, 1);
    assert!(errors.is_empty());
    assert_eq!(imported.get("home").unwrap().port, 1080);
    let (added, errors) = imported.import_txt("http://a.example:8080\nnonsense\n");
    assert_eq!(added, 1);
    assert_eq!(errors.len(), 1);
}

// ---------- extensions ----------

#[test]
fn extensions_mv2_host_permissions_normalised() {
    let m = Manifest::parse(
        r#"{"name":"Old","version":"1.2","manifest_version":2,
            "permissions":["tabs","https://*.example.com/*","<all_urls>"]}"#,
    )
    .unwrap();
    assert_eq!(m.permissions, vec!["tabs"]);
    assert_eq!(m.host_permissions.len(), 2);
    assert!(m.is_valid());
}

#[test]
fn extensions_manifest_validation() {
    let bad = Manifest::parse(
        r#"{"name":"X","version":"1.x","manifest_version":4,"permissions":[]}"#,
    )
    .unwrap();
    assert!(!bad.is_valid());
    assert!(bad.validate().len() >= 2);
    let mv3_blocking = Manifest::parse(
        r#"{"name":"X","version":"1","manifest_version":3,
            "permissions":["webRequestBlocking"]}"#,
    )
    .unwrap();
    assert!(!mv3_blocking.is_valid());
}

#[test]
fn extensions_unpacked_install_and_permissions() {
    let mut mgr = ExtensionManager::new();
    let manifest = r#"{"name":"Demo","version":"1.0","manifest_version":3,
        "background":{"service_worker":"bg.js"},
        "permissions":["storage","tabs"],"optional_permissions":["history"]}"#;
    // Missing background file -> refused.
    assert!(mgr.install_unpacked(&["manifest.json"], manifest, &[]).is_err());
    let id = mgr
        .install_unpacked(&["manifest.json", "bg.js"], manifest, &["storage"])
        .unwrap();
    let ext = mgr.get(&id).unwrap();
    assert!(ext.has_permission("storage"));
    assert_eq!(ext.permission_state("tabs"), PermissionState::Pending);
    assert_eq!(ext.permission_state("debugger"), PermissionState::Undeclared);
    // Undeclared can never be granted.
    assert!(!mgr.get_mut(&id).unwrap().grant_permission("debugger"));
    assert!(mgr.get_mut(&id).unwrap().grant_permission("history"));
    assert!(mgr.get_mut(&id).unwrap().deny_permission("tabs"));
    assert_eq!(mgr.get(&id).unwrap().permission_state("tabs"), PermissionState::Denied);
    // Disable removes effective permission; remove deletes.
    assert!(mgr.set_enabled(&id, false));
    assert!(!mgr.get(&id).unwrap().has_permission("storage"));
    assert!(mgr.remove(&id));
    assert!(mgr.list().is_empty());
}

#[test]
fn extensions_storage_quota() {
    let mut mgr = ExtensionManager::new();
    let id = mgr
        .install_unpacked(
            &["manifest.json"],
            r#"{"name":"Store","version":"1","manifest_version":3,"permissions":["storage"]}"#,
            &["storage"],
        )
        .unwrap();
    let ext = mgr.get_mut(&id).unwrap();
    ext.storage_quota_bytes = 100;
    assert!(ext.try_write_storage(60).is_ok());
    assert!(ext.try_write_storage(41).is_err());
    assert_eq!(ext.storage_used_bytes, 60); // failed write did not mutate
    assert_eq!(ext.storage_remaining(), 40);
    ext.clear_storage();
    assert_eq!(ext.storage_remaining(), 100);
}

#[test]
fn extensions_update_check_and_version_compare() {
    assert_eq!(compare_versions("1.10", "1.9"), std::cmp::Ordering::Greater);
    assert_eq!(compare_versions("1.0", "1.0.0"), std::cmp::Ordering::Equal);
    assert_eq!(compare_versions("2", "10"), std::cmp::Ordering::Less);
    let mut mgr = ExtensionManager::new();
    let id = mgr
        .install_unpacked(
            &["manifest.json"],
            r#"{"name":"Up","version":"1.0","manifest_version":3,"permissions":[],
                "update_url":"https://example.com/updates.xml"}"#,
            &[],
        )
        .unwrap();
    let updates = mgr.updates_available(&[(&id, "1.1")]);
    assert_eq!(updates.len(), 1);
    assert!(updates[0].update_available());
    assert!(mgr.updates_available(&[(&id, "1.0")]).is_empty());
}

#[test]
fn extensions_api_compatibility_table() {
    assert_eq!(api_compat("storage").unwrap().beeroom, ApiSupport::Full);
    assert_eq!(api_compat("debugger").unwrap().beeroom, ApiSupport::Unsupported);
    assert!(!api_compat("webRequestBlocking").unwrap().mv3);
    let m = Manifest::parse(
        r#"{"name":"X","version":"1","manifest_version":3,
            "permissions":["storage","debugger"]}"#,
    )
    .unwrap();
    assert_eq!(compatibility_score(&m), 50);
    let validated = validate_unpacked(
        &["manifest.json"],
        r#"{"name":"X","version":"1","manifest_version":3,"permissions":["storage"]}"#,
    );
    assert!(validated.is_ok());
}

// ---------- settings ----------

#[test]
fn settings_search_engines_builtin_and_custom() {
    let mut s = Settings::default();
    assert!(s.all_search_engines().len() >= 9);
    s.set_search_engine("g").unwrap();
    assert_eq!(s.search_engine, "google");
    assert!(s.search_template.contains("google"));
    assert!(s.set_search_engine("nope").is_err());
    let custom = SettingsEngine::new("My Search", "ms", "https://search.example/?q={query}")
        .unwrap();
    s.add_custom_search_engine(custom).unwrap();
    // Keyword collision with a built-in is refused.
    let clash = SettingsEngine::new("Clone", "g", "https://x.example/?q={query}").unwrap();
    assert!(s.add_custom_search_engine(clash).is_err());
    s.set_search_engine("ms").unwrap();
    assert_eq!(s.search_engine, "My Search");
    assert!(s.remove_custom_search_engine("ms"));
}

#[test]
fn settings_theme_config_apply_and_rollback() {
    let mut s = Settings::default();
    let mut theme = s.theme_config();
    theme.accent = "#FF8800".into();
    theme.transparency = 80;
    theme.toolbar_placement = "top".into();
    theme.wallpaper = "https://example.com/wall.jpg".into();
    s.apply_theme_config(&theme).unwrap();
    assert_eq!(s.accent, "#FF8800");
    assert!(!s.toolbar_bottom);
    theme.accent = "orange".into();
    assert!(s.apply_theme_config(&theme).is_err());
    assert_eq!(s.accent, "#FF8800"); // rolled back
}

#[test]
fn settings_toml_round_trip_new_fields() {
    let mut s = Settings::default();
    s.transparency = 85;
    s.toolbar_placement = "hidden".into();
    s.toolbar_bottom = false;
    s.wallpaper = "/sdcard/wall.jpg".into();
    s.add_custom_search_engine(
        SettingsEngine::new("Mine", "mine", "https://mine.example/?q={query}").unwrap(),
    )
    .unwrap();
    let restored = Settings::import_toml(&s.export_toml()).unwrap();
    assert_eq!(restored.transparency, 85);
    assert_eq!(restored.toolbar_placement, "hidden");
    assert_eq!(restored.wallpaper, "/sdcard/wall.jpg");
    assert_eq!(restored.custom_search_engines.len(), 1);
    assert_eq!(restored.custom_search_engines[0].keyword, "mine");
    assert!(Settings::import_toml("[appearance]\ntoolbar_placement = \"side\"\n").is_err());
    assert!(Settings::import_toml("[appearance]\ntransparency = 101\n").is_err());
}

#[test]
fn settings_backup_manifest_verify() {
    let s = Settings::default();
    let toml = s.to_toml();
    let manifest = s.backup_manifest(NOW, &[("bookmarks.html", "<DL></DL>")]);
    assert_eq!(manifest.entries.len(), 2);
    let text = manifest.serialize();
    let parsed = BackupManifest::parse(&text).unwrap();
    assert_eq!(parsed, manifest);
    assert!(parsed
        .verify(&[("settings.toml", &toml), ("bookmarks.html", "<DL></DL>")])
        .is_empty());
    let problems = parsed.verify(&[("settings.toml", "tampered")]);
    assert_eq!(problems.len(), 2); // size mismatch + missing file
    assert!(BackupManifest::parse("nonsense").is_err());
}

// ---------- privacy ----------

#[test]
fn privacy_clear_data_builder_and_ranges() {
    let plan = ClearDataPlan::builder()
        .cache(true)
        .cookies(true)
        .history(true)
        .range(TimeRange::LastDay)
        .build();
    assert_eq!(plan.categories(), vec!["history", "cookies", "cache"]);
    assert!(plan.describe().contains("last 24 hours"));
    assert_eq!(TimeRange::LastHour.cutoff(NOW), Some(NOW - 3600));
    assert!(TimeRange::LastHour.contains(NOW - 60, NOW));
    assert!(!TimeRange::LastHour.contains(NOW - 7200, NOW));
    assert!(TimeRange::AllTime.contains(0, NOW));
    assert_eq!(TimeRange::parse("week"), Some(TimeRange::LastWeek));
    assert!(ClearDataPlan::everything().categories().contains(&"passwords"));
}

#[test]
fn privacy_site_permissions_override_globals() {
    let policy = PrivacyPolicy::default();
    let mut store = SitePermissionStore::new();
    assert_eq!(store.effective("https://a.example", &policy).camera, Permission::Ask);
    assert!(store.set("https://a.example", "camera", Some(Permission::Block)));
    assert!(!store.set("https://a.example", "bogus", Some(Permission::Block)));
    let eff = store.effective("https://a.example", &policy);
    assert_eq!(eff.camera, Permission::Block);
    assert_eq!(eff.microphone, Permission::Ask); // inherited
    assert_eq!(store.origins(), vec!["https://a.example"]);
    assert!(store.clear_site("https://a.example"));
    assert_eq!(store.effective("https://a.example", &policy).camera, Permission::Ask);
}

#[test]
fn privacy_cookie_controls_and_tracking_levels() {
    let mut cookies = CookieControls::default();
    assert_eq!(cookies.decide("tracker.example", true), Permission::Block);
    assert_eq!(cookies.decide("site.example", false), Permission::Allow);
    cookies.allow_host("tracker.example");
    assert_eq!(cookies.decide("tracker.example", true), Permission::Allow);
    cookies.block_host("site.example");
    assert_eq!(cookies.decide("site.example", false), Permission::Block);
    assert!(TrackingProtectionLevel::Strict.blocks_fingerprinting());
    assert!(!TrackingProtectionLevel::Standard.blocks_fingerprinting());
    assert_eq!(
        TrackingProtectionLevel::parse("strict"),
        Some(TrackingProtectionLevel::Strict)
    );
    let mut policy = PrivacyPolicy::default();
    policy.set_tracking_level(TrackingProtectionLevel::Off);
    assert!(!policy.tracking_protection);
    policy.set_tracking_level(TrackingProtectionLevel::Strict);
    assert!(policy.tracking_protection);
    assert_eq!(policy.third_party_cookies, Permission::Block);
}

// ---------- session ----------

#[test]
fn session_snapshot_round_trip_and_restore() {
    let mut tabs = TabManager::new();
    let a = tabs.open("https://example.com", false);
    tabs.set_title(a, "Example\tTabbed\nTitle");
    tabs.set_group(a, Some("work"));
    tabs.set_pinned(a, true);
    tabs.open("https://secret.example", true); // private: excluded
    let b = tabs.open("https://rust-lang.org", false);
    tabs.set_active(b);
    let snap = SessionSnapshot::from_tab_manager(&tabs, NOW, false);
    assert_eq!(snap.tabs.len(), 2);
    assert!(snap.should_offer_restore()); // crashed + has tabs
    let parsed = SessionSnapshot::parse(&snap.serialize()).unwrap();
    assert_eq!(parsed, snap);
    assert_eq!(parsed.tabs[0].title, "Example\tTabbed\nTitle");
    let mut restored_tabs = TabManager::new();
    assert_eq!(parsed.restore_into(&mut restored_tabs), 2);
    assert_eq!(restored_tabs.tabs()[0].group.as_deref(), Some("work"));
    assert!(restored_tabs.tabs()[0].pinned);
    assert_eq!(
        restored_tabs.get(restored_tabs.active().unwrap()).unwrap().url,
        "https://rust-lang.org"
    );
}

#[test]
fn session_crash_flag_and_bad_input() {
    let mut snap = SessionSnapshot::default();
    assert!(!snap.should_offer_restore());
    snap.mark_running();
    assert!(!snap.clean_shutdown);
    snap.mark_clean_shutdown();
    assert!(snap.clean_shutdown);
    assert!(SessionSnapshot::parse("garbage").is_err());
    assert!(SessionSnapshot::parse("beeroom-session v99\n").is_err());
    assert!(SessionSnapshot::parse("beeroom-session v1\nbogus line\n").is_err());
}

#[test]
fn session_recently_closed_stack() {
    let mut closed = RecentlyClosed::new();
    closed.capacity = 2;
    closed.push("https://a.example", "A", NOW);
    closed.push("https://b.example", "B", NOW + 1);
    closed.push("https://c.example", "C", NOW + 2);
    assert_eq!(closed.len(), 2); // oldest dropped
    assert_eq!(closed.list()[0].url, "https://c.example");
    assert_eq!(closed.pop().unwrap().url, "https://c.example");
    assert_eq!(closed.pop().unwrap().url, "https://b.example");
    assert!(closed.pop().is_none());
}

// ---------- search / omnibox ----------

#[test]
fn search_classify_url_vs_query() {
    assert_eq!(classify("example.com"), OmniboxKind::Url);
    assert_eq!(classify("sub.example.co.uk/path?q=1"), OmniboxKind::Url);
    assert_eq!(classify("https://example.com"), OmniboxKind::Url);
    assert_eq!(classify("localhost:8080/dev"), OmniboxKind::Url);
    assert_eq!(classify("192.168.1.1/admin"), OmniboxKind::Url);
    assert_eq!(classify("about:home"), OmniboxKind::Internal);
    assert_eq!(classify("hello world"), OmniboxKind::Search);
    assert_eq!(classify("rust"), OmniboxKind::Search);
    assert_eq!(classify("what is example.com"), OmniboxKind::Search);
    assert_eq!(classify("file.txt"), OmniboxKind::Url); // host-like; documented tradeoff
}

#[test]
fn search_resolve_and_engine_urls() {
    let tpl = "https://duckduckgo.com/?q={query}";
    assert_eq!(resolve("example.com", tpl), "https://example.com");
    assert_eq!(resolve("localhost:3000", tpl), "http://localhost:3000");
    assert_eq!(resolve("192.168.0.1", tpl), "http://192.168.0.1");
    assert_eq!(resolve("a b&c", tpl), "https://duckduckgo.com/?q=a%20b%26c");
    assert_eq!(build_search_url("https://x.example/?q=", "hi there"),
               "https://x.example/?q=hi%20there");
    let google = builtin_search_engine("g").unwrap();
    assert_eq!(google.name, "google");
    assert_eq!(
        google.search_url("rust lifetimes"),
        "https://www.google.com/search?q=rust%20lifetimes"
    );
    assert!(SearchEngine::new("Bad", "bad", "https://x.example/").is_err());
}

#[test]
fn search_keyword_prefix() {
    let engines = beeroom_core::search::builtin_search_engines();
    let (engine, query) = keyword_search("yt lofi beats", &engines).unwrap();
    assert_eq!(engine.name, "youtube");
    assert_eq!(query, "lofi beats");
    assert!(keyword_search("unknownkw hello", &engines).is_none());
    assert!(keyword_search("g", &engines).is_none());
}
