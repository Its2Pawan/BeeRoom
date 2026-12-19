package com.beeroom.browser.core

/**
 * Bridge to the Rust core (libbeeroom_core.so, built by
 * scripts/build-rust.sh with cargo-ndk).
 *
 * Boundary design: string command in, JSON string out — see
 * rust-core/src/jni.rs `handle_command`. Every typed method below maps
 * 1:1 onto a Rust module and returns [Result]: when the native library
 * is not linked (scaffold builds, UI previews, tests) the call fails
 * honestly with [CoreUnavailable] instead of returning fake data. The
 * UI then falls back to [SampleData] and badges itself as such.
 *
 * Command vocabulary (module.method [args...]):
 *  - browser.rs    omnibox, version
 *  - tabs.rs       session.snapshot / session.restore, tabs.open/close/group
 *  - storage.rs    bookmarks.list/add/remove, history.list/search/clear
 *  - downloads.rs  downloads.list/pause/resume/cancel
 *  - proxy.rs      proxy.list/add/remove/test/import/export, proxy.active
 *  - extensions.rs extensions.list/enable/disable/remove/install_unpacked
 *  - settings.rs   settings.get/set/default, theme.get/set
 *  - privacy.rs    privacy.clear, privacy.permissions, privacy.tracking
 *  - security.rs   security.check_url
 */
interface BeeRoomCore {
    val isAvailable: Boolean

    // browser.rs
    fun version(): Result<String>
    fun omnibox(text: String): Result<String>

    // tabs.rs — session
    fun sessionSnapshot(): Result<String>
    fun sessionRestore(snapshot: String): Result<String>
    fun tabOpen(url: String, private: Boolean): Result<String>
    fun tabClose(tabId: Long): Result<String>
    fun tabSetGroup(tabId: Long, group: String?): Result<String>

    // storage.rs — bookmarks & history
    fun bookmarksList(): Result<String>
    fun bookmarkAdd(title: String, url: String, folder: String): Result<String>
    fun bookmarkRemove(id: Long): Result<String>
    fun historyList(limit: Int): Result<String>
    fun historySearch(query: String): Result<String>
    fun historyClear(range: ClearRange): Result<String>

    // downloads.rs
    fun downloadsList(): Result<String>
    fun downloadPause(id: Long): Result<String>
    fun downloadResume(id: Long): Result<String>
    fun downloadCancel(id: Long): Result<String>

    // proxy.rs
    fun proxyList(): Result<String>
    fun proxyAdd(profileJson: String): Result<String>
    fun proxyRemove(id: Long): Result<String>
    fun proxySetEnabled(id: Long, enabled: Boolean): Result<String>
    fun proxyTest(id: Long): Result<String>
    fun proxyImport(text: String): Result<String>
    fun proxyExport(): Result<String>
    fun proxyActive(): Result<String>

    // extensions.rs
    fun extensionsList(): Result<String>
    fun extensionSetEnabled(id: String, enabled: Boolean): Result<String>
    fun extensionRemove(id: String): Result<String>
    fun extensionInstallUnpacked(path: String): Result<String>

    // settings.rs + theme
    fun settingsGet(): Result<String>
    fun settingsSet(settingsJson: String): Result<String>
    fun defaultSettings(): Result<String>
    fun themeGet(): Result<String>
    fun themeSet(themeJson: String): Result<String>

    // privacy.rs / security.rs
    fun privacyClear(planJson: String): Result<String>
    fun sitePermissionsList(): Result<String>
    fun sitePermissionSet(origin: String, permission: String, granted: Boolean): Result<String>
    fun trackingProtectionSet(level: TrackingProtection): Result<String>
    fun securityCheckUrl(url: String): Result<String>
}

class CoreUnavailable : IllegalStateException(
    "Rust core not linked yet (scripts/build-rust.sh). " +
        "BeeRoom does not fake core data; UI is showing marked sample data.",
)

object RustBridge : BeeRoomCore {

    private val loaded: Boolean = try {
        System.loadLibrary("beeroom_core")
        true
    } catch (_: UnsatisfiedLinkError) {
        false // scaffold build without the .so; UI must handle gracefully
    } catch (_: SecurityException) {
        false
    }

    override val isAvailable: Boolean get() = loaded

    /**
     * Single JNI entry point implemented in rust-core/src/jni.rs.
     * Declared `external`; only ever invoked when [loaded] is true, so a
     * missing .so surfaces as [CoreUnavailable], never as a crash.
     */
    @JvmStatic
    private external fun nativeCommand(command: String): String

    /** Raw command escape hatch. Returns JSON or an error JSON. */
    fun command(command: String): String =
        if (loaded) runCatching { nativeCommand(command) }
            .getOrElse { """{"error":"native call failed: ${it.message}"}""" }
        else """{"error":"rust core not linked yet (scripts/build-rust.sh)"}"""

    private fun call(command: String): Result<String> =
        if (!loaded) Result.failure(CoreUnavailable())
        else runCatching { nativeCommand(command) }

    /** Minimal JSON string escaping for values embedded in commands. */
    private fun esc(value: String): String = value
        .replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")

    // browser.rs
    override fun version() = call("version")
    override fun omnibox(text: String) = call("omnibox ${esc(text)}")

    // tabs.rs
    override fun sessionSnapshot() = call("session.snapshot")
    override fun sessionRestore(snapshot: String) = call("session.restore ${esc(snapshot)}")
    override fun tabOpen(url: String, private: Boolean) =
        call("tabs.open ${if (private) "private" else "normal"} ${esc(url)}")
    override fun tabClose(tabId: Long) = call("tabs.close $tabId")
    override fun tabSetGroup(tabId: Long, group: String?) =
        call("tabs.group $tabId ${group?.let(::esc) ?: "-"}")

    // storage.rs
    override fun bookmarksList() = call("bookmarks.list")
    override fun bookmarkAdd(title: String, url: String, folder: String) =
        call("bookmarks.add {\"title\":\"${esc(title)}\",\"url\":\"${esc(url)}\",\"folder\":\"${esc(folder)}\"}")
    override fun bookmarkRemove(id: Long) = call("bookmarks.remove $id")
    override fun historyList(limit: Int) = call("history.list $limit")
    override fun historySearch(query: String) = call("history.search ${esc(query)}")
    override fun historyClear(range: ClearRange) = call("history.clear ${range.name}")

    // downloads.rs
    override fun downloadsList() = call("downloads.list")
    override fun downloadPause(id: Long) = call("downloads.pause $id")
    override fun downloadResume(id: Long) = call("downloads.resume $id")
    override fun downloadCancel(id: Long) = call("downloads.cancel $id")

    // proxy.rs — profile JSON never carries a password back to the UI;
    // the core stores credentials and redacts them (proxy.rs redacted_url).
    override fun proxyList() = call("proxy.list")
    override fun proxyAdd(profileJson: String) = call("proxy.add ${esc(profileJson)}")
    override fun proxyRemove(id: Long) = call("proxy.remove $id")
    override fun proxySetEnabled(id: Long, enabled: Boolean) =
        call("proxy.enable $id $enabled")
    override fun proxyTest(id: Long) = call("proxy.test $id")
    override fun proxyImport(text: String) = call("proxy.import ${esc(text)}")
    override fun proxyExport() = call("proxy.export")
    override fun proxyActive() = call("proxy.active")

    // extensions.rs
    override fun extensionsList() = call("extensions.list")
    override fun extensionSetEnabled(id: String, enabled: Boolean) =
        call("extensions.enable ${esc(id)} $enabled")
    override fun extensionRemove(id: String) = call("extensions.remove ${esc(id)}")
    override fun extensionInstallUnpacked(path: String) =
        call("extensions.install_unpacked ${esc(path)}")

    // settings.rs + theme (ui/themes/*.toml validated by the core)
    override fun settingsGet() = call("settings.get")
    override fun settingsSet(settingsJson: String) = call("settings.set ${esc(settingsJson)}")
    override fun defaultSettings() = call("settings.default")
    override fun themeGet() = call("theme.get")
    override fun themeSet(themeJson: String) = call("theme.set ${esc(themeJson)}")

    // privacy.rs / security.rs
    override fun privacyClear(planJson: String) = call("privacy.clear ${esc(planJson)}")
    override fun sitePermissionsList() = call("privacy.permissions")
    override fun sitePermissionSet(origin: String, permission: String, granted: Boolean) =
        call("privacy.permission ${esc(origin)} ${esc(permission)} $granted")
    override fun trackingProtectionSet(level: TrackingProtection) =
        call("privacy.tracking ${level.name}")
    override fun securityCheckUrl(url: String) = call("security.check_url ${esc(url)}")
}
