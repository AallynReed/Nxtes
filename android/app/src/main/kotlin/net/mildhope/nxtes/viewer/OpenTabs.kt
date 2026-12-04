package net.mildhope.nxtes.viewer

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
class TabPlace(val id: String, val page: Int = 0, val along: Float = 0f)

@Serializable
class TabSession(val tabs: List<TabPlace> = emptyList(), val current: String? = null)

/** The open tabs, the one in front and where each was scrolled, so the app reopens as it was left. */
class OpenTabs(context: Context) {
    private val prefs = context.getSharedPreferences("tabs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    val saved: TabSession = runCatching { json.decodeFromString<TabSession>(prefs.getString(KEY, null)!!) }.getOrDefault(TabSession())
    private val places = saved.tabs.associateBy { it.id }.toMutableMap()

    /** Puts a newly made viewport where its tab was left, once. */
    fun restore(id: String, viewport: ViewportState) {
        places.remove(id)?.let { viewport.goToPlace(it.page, it.along) }
    }

    fun save(tabIds: List<String>, current: String?, viewports: Map<String, ViewportState>) {
        val tabs = tabIds.map { id ->
            viewports[id]?.place()?.let { (page, along) -> TabPlace(id, page, along) } ?: places[id] ?: TabPlace(id)
        }
        prefs.edit().putString(KEY, json.encodeToString(TabSession(tabs, current))).apply()
    }

    private companion object {
        const val KEY = "session"
    }
}
