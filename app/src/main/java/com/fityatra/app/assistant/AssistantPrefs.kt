package com.fityatra.app.assistant

import android.content.Context
import java.time.LocalDate

/**
 * Voice coach preferences. Kept in SharedPreferences rather than the Room settings row so the
 * database schema doesn't change.
 */
class AssistantPrefs(context: Context) {
    enum class GreetMode(val label: String) { DAILY("Once a day"), EVERY_OPEN("Every time I open the app"), OFF("Off") }

    private val prefs = context.applicationContext.getSharedPreferences("assistant", Context.MODE_PRIVATE)

    var greetMode: GreetMode
        get() = runCatching { GreetMode.valueOf(prefs.getString("greet", null) ?: "DAILY") }.getOrDefault(GreetMode.DAILY)
        set(v) = prefs.edit().putString("greet", v.name).apply()

    /** Speak replies aloud (otherwise text only). */
    var voiceOn: Boolean
        get() = prefs.getBoolean("voice", true)
        set(v) = prefs.edit().putBoolean("voice", v).apply()

    /** Start listening automatically after Yatri asks a question. */
    var handsFree: Boolean
        get() = prefs.getBoolean("handsFree", true)
        set(v) = prefs.edit().putBoolean("handsFree", v).apply()

    private var lastGreeted: String?
        get() = prefs.getString("lastGreeted", null)
        set(v) = prefs.edit().putString("lastGreeted", v).apply()

    /** True when the assistant should open by itself as the app starts. */
    fun shouldGreet(today: LocalDate = LocalDate.now()): Boolean = when (greetMode) {
        GreetMode.OFF -> false
        GreetMode.EVERY_OPEN -> true
        GreetMode.DAILY -> lastGreeted != today.toString()
    }

    fun markGreeted(today: LocalDate = LocalDate.now()) { lastGreeted = today.toString() }
}
