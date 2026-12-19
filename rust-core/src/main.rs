//! Desktop demo / smoke binary: `cargo run -p beeroom-core -- demo`

use beeroom_core::bookmarks::BookmarkTree;
use beeroom_core::downloads::DownloadManager;
use beeroom_core::extensions::{ExtensionManager, Manifest};
use beeroom_core::history::History;
use beeroom_core::privacy::{ClearDataPlan, TimeRange, TrackingProtectionLevel};
use beeroom_core::proxy::{ProxyManager, ProxyProfile, ProxyTestResult};
use beeroom_core::search::{classify, resolve};
use beeroom_core::session::SessionSnapshot;
use beeroom_core::settings::Settings;
use beeroom_core::tabs::TabManager;

fn main() {
    let arg = std::env::args().nth(1).unwrap_or_else(|| "demo".into());
    match arg.as_str() {
        "version" => println!("beeroom-core {}", beeroom_core::VERSION),
        _ => {
            let mut settings = Settings::default();
            println!("theme={} accent={}", settings.theme, settings.accent);
            settings.set_search_engine("brave").expect("builtin engine");
            println!(
                "search={} engines={}",
                settings.search_engine,
                settings.all_search_engines().len()
            );
            let theme = settings.theme_config();
            println!(
                "theme_config amoled={} blur={} transparency={} toolbar={}",
                theme.amoled_black, theme.blur_intensity, theme.transparency,
                theme.toolbar_placement
            );
            let manifest = settings.backup_manifest(1_700_000_000, &[]);
            println!("backup entries={}", manifest.entries.len());

            let mut tabs = TabManager::new();
            tabs.open("https://example.com", false);
            tabs.open("about:home", true);
            println!(
                "tabs={} snapshot_lines={}",
                tabs.tabs().len(),
                tabs.snapshot().lines().count()
            );
            let session = SessionSnapshot::from_tab_manager(&tabs, 1_700_000_000, false);
            let restored =
                SessionSnapshot::parse(&session.serialize()).expect("session round-trip");
            println!(
                "session tabs={} offer_restore={}",
                restored.tabs.len(),
                restored.should_offer_restore()
            );

            for input in ["example.com", "rust lifetimes", "localhost:8080/dev"] {
                println!(
                    "omnibox {input:?} kind={:?} -> {}",
                    classify(input),
                    resolve(input, &settings.search_template)
                );
            }

            let mut bookmarks = BookmarkTree::new();
            let dev = bookmarks.ensure_folder_path("Dev/Rust", 1_700_000_000);
            bookmarks.add_bookmark(
                dev,
                "Rust Book",
                "https://doc.rust-lang.org/book/",
                1_700_000_000,
            );
            bookmarks.add_bookmark(0, "Example", "https://example.com", 1_700_000_000);
            println!(
                "bookmarks={} search_rust={} html_bytes={}",
                bookmarks.count(),
                bookmarks.search("rust").len(),
                bookmarks.export_netscape_html().len()
            );

            let mut history = History::new();
            history.record_typed("https://example.com", "Example", 1_700_000_000, true);
            history.record("https://example.com", "Example", 1_700_000_100);
            history.record("https://rust-lang.org", "Rust", 1_700_000_200);
            println!(
                "history visits={} top={:?}",
                history.len(),
                history
                    .top_sites(2, 1_700_000_300)
                    .iter()
                    .map(|s| s.0.as_str())
                    .collect::<Vec<_>>()
            );

            let mut downloads = DownloadManager::new(2);
            let first = downloads.enqueue("https://x.dev/a.zip", "a.zip", 1_700_000_000);
            downloads.enqueue("https://x.dev/a.zip", "a.zip", 1_700_000_000);
            if let Some(d) = downloads.get_mut(first) {
                d.on_bytes(512, Some(1024));
                d.update_speed(512, 1.0);
                println!(
                    "download {} progress={:?} eta={:?}",
                    d.filename,
                    d.progress(),
                    d.eta_seconds()
                );
            }
            println!(
                "downloads queued={} active={}",
                downloads.list().len(),
                downloads.active_count()
            );

            let mut proxies = ProxyManager::new();
            let mut proxy =
                ProxyProfile::parse_url("home", "socks5://user:secret@127.0.0.1:1080")
                    .expect("valid proxy");
            proxy.record_test(ProxyTestResult::success(1_700_000_000, 42));
            println!(
                "proxy={} flag={} avg_latency={:?}",
                proxy.redacted_url(),
                proxy.chromium_proxy_server(),
                proxy.avg_latency_ms()
            );
            proxies.add(proxy).expect("add proxy");
            proxies.assign("*.example.com", "home").expect("assign proxy");
            println!(
                "proxy_for_host={:?}",
                proxies
                    .profile_for_host("www.example.com")
                    .map(|p| p.name.as_str())
            );

            let manifest = Manifest::parse(
                r#"{"name":"Demo","version":"1.0","manifest_version":3,
                    "permissions":["storage","tabs"],"host_permissions":["<all_urls>"]}"#,
            )
            .expect("valid manifest");
            println!("extension={} risk={:?}", manifest.name, manifest.risk());
            let mut extensions = ExtensionManager::new();
            let id = extensions
                .install_unpacked(
                    &["manifest.json", "bg.js"],
                    r#"{"name":"Demo","version":"1.0","manifest_version":3,
                        "background":{"service_worker":"bg.js"},
                        "permissions":["storage"]}"#,
                    &["storage"],
                )
                .expect("install unpacked");
            println!(
                "installed id={} has_storage={}",
                id,
                extensions
                    .get(&id)
                    .map(|e| e.has_permission("storage"))
                    .unwrap_or(false)
            );

            let plan = ClearDataPlan::builder()
                .cache(true)
                .cookies(true)
                .history(true)
                .range(TimeRange::LastDay)
                .build();
            println!(
                "clear_plan={} tracking={}",
                plan.describe(),
                TrackingProtectionLevel::Strict.as_str()
            );
        }
    }
}
