package com.example.ui.theme

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class StudioThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System")
}

class ThemePreferenceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _themeMode = MutableStateFlow(loadInitial())
    val themeMode: StateFlow<StudioThemeMode> = _themeMode.asStateFlow()

    private fun loadInitial(): StudioThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, StudioThemeMode.DARK.name)
        return StudioThemeMode.entries.firstOrNull { it.name == raw } ?: StudioThemeMode.DARK
    }

    fun setThemeMode(mode: StudioThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun cycleThemeMode(): StudioThemeMode {
        val next = when (_themeMode.value) {
            StudioThemeMode.DARK -> StudioThemeMode.LIGHT
            StudioThemeMode.LIGHT -> StudioThemeMode.SYSTEM
            StudioThemeMode.SYSTEM -> StudioThemeMode.DARK
        }
        setThemeMode(next)
        return next
    }

    companion object {
        private const val PREFS_NAME = "forge_studio_ui_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
