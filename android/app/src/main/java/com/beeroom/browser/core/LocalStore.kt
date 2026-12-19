package com.beeroom.browser.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Real on-device storage (SharedPreferences + JSON) for bookmarks,
 * history, tabs, settings and theme. This is live user data, not
 * sample data. Private tabs are never persisted. When the Rust core
 * .so is linked it mirrors these through RustBridge commands.
 */
class LocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("beeroom", Context.MODE_PRIVATE)

    data class Snapshot(
        val tabs: List<TabUi>,
        val bookmarks: List<Bookmark>,
        val history: List<HistoryEntry>,
        val engineMode: EngineMode?,
        val searchEngine: SearchEngine?,
        val themeMode: ThemeMode?,
        val accentArgb: Long?,
    )

    fun load(): Snapshot {
        fun arr(key: String): JSONArray =
            runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrDefault(JSONArray())

        val tabs = (0 until arr("tabs").length()).mapNotNull { i ->
            val o = arr("tabs").optJSONObject(i) ?: return@mapNotNull null
            TabUi(o.optLong("id", i + 1L), o.optString("title", "New tab"),
                o.optString("url", "beeroom://start"))
        }
        val bookmarks = (0 until arr("bookmarks").length()).mapNotNull { i ->
            val o = arr("bookmarks").optJSONObject(i) ?: return@mapNotNull null
            Bookmark(o.optLong("id"), o.optString("title"), o.optString("url"),
                o.optString("folder", "Bookmarks bar"), o.optLong("addedAt"))
        }
        val history = (0 until arr("history").length()).mapNotNull { i ->
            val o = arr("history").optJSONObject(i) ?: return@mapNotNull null
            HistoryEntry(o.optLong("id"), o.optString("title"), o.optString("url"),
                o.optLong("at"), o.optInt("count", 1))
        }
        return Snapshot(
            tabs = tabs, bookmarks = bookmarks, history = history,
            engineMode = prefs.getString("engineMode", null)
                ?.let { runCatching { EngineMode.valueOf(it) }.getOrNull() },
            searchEngine = prefs.getString("searchEngine", null)
                ?.let { runCatching { SearchEngine.valueOf(it) }.getOrNull() },
            themeMode = prefs.getString("themeMode", null)
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() },
            accentArgb = prefs.getString("accentArgb", null)?.toLongOrNull(),
        )
    }

    fun save(
        tabs: List<TabUi>, bookmarks: List<Bookmark>, history: List<HistoryEntry>,
        settings: SettingsState, theme: ThemeSettings,
    ) {
        val tabsJson = JSONArray()
        tabs.filter { !it.isPrivate }.forEach {
            tabsJson.put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url))
        }
        val bmJson = JSONArray()
        bookmarks.forEach {
            bmJson.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("url", it.url).put("folder", it.folder).put("addedAt", it.addedAtEpochMs))
        }
        val histJson = JSONArray()
        history.take(500).forEach {
            histJson.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("url", it.url).put("at", it.visitedAtEpochMs).put("count", it.visitCount))
        }
        prefs.edit()
            .putString("tabs", tabsJson.toString())
            .putString("bookmarks", bmJson.toString())
            .putString("history", histJson.toString())
            .putString("engineMode", settings.engineMode.name)
            .putString("searchEngine", settings.searchEngine.name)
            .putString("themeMode", theme.mode.name)
            .putString("accentArgb", theme.accentArgb.toString())
            .apply()
    }
}
