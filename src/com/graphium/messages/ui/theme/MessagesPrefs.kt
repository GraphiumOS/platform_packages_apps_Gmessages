package com.graphium.messages.ui.theme

import android.content.Context

object MessagesPrefs {
    private const val PREFS = "messages_prefs"
    private const val KEY_THEME_MODE = "ui_theme_mode"
    private const val KEY_DYNAMIC_COLOR = "ui_dynamic_color"

    enum class MessagesThemeMode(val label: String) {
        SYSTEM("System"),
        LIGHT("Light"),
        DARK("Dark"),
        AMOLED("AMOLED"),
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getThemeMode(context: Context): MessagesThemeMode {
        val raw = prefs(context).getString(KEY_THEME_MODE, MessagesThemeMode.SYSTEM.name)
        return MessagesThemeMode.entries.firstOrNull { it.name == raw } ?: MessagesThemeMode.SYSTEM
    }

    fun setThemeMode(context: Context, mode: MessagesThemeMode) {
        prefs(context).edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun isDynamicColor(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DYNAMIC_COLOR, true)

    fun setDynamicColor(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
    }
}
