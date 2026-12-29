package io.github.shoalapps.cuttlecinema

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What only a computer remembers: how the window was, and how loud. */
class WindowMemory(context: Context) {
    @Serializable
    data class State(val width: Int = 1280, val height: Int = 800, val maximised: Boolean = false, val volume: Float = 100f)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val prefs = context.getSharedPreferences("window", Context.MODE_PRIVATE)
    var state = prefs.getString("state", null)?.let { runCatching { json.decodeFromString<State>(it) }.getOrNull() } ?: State(); private set

    fun change(how: (State) -> State) {
        val next = how(state)
        if (next == state) return
        state = next
        prefs.edit().putString("state", json.encodeToString(next)).apply()
    }
}
