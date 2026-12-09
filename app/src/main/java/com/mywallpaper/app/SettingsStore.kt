package com.mywallpaper.app

import android.content.Context
import com.mywallpaper.Sensitivity

/** All user settings, stored in SharedPreferences "settings". */
class SettingsStore(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var timerMinutes: Int
        get() = prefs.getInt("timerMinutes", 10)
        set(v) = prefs.edit().putInt("timerMinutes", v).apply()

    var shakeEnabled: Boolean
        get() = prefs.getBoolean("shakeEnabled", true)
        set(v) = prefs.edit().putBoolean("shakeEnabled", v).apply()

    var sensitivity: Sensitivity
        get() = runCatching { Sensitivity.valueOf(prefs.getString("sensitivity", null)!!) }
            .getOrDefault(Sensitivity.MEDIUM)
        set(v) = prefs.edit().putString("sensitivity", v.name).apply()

    var ballEnabled: Boolean
        get() = prefs.getBoolean("ballEnabled", false)
        set(v) = prefs.edit().putBoolean("ballEnabled", v).apply()

    var ballX: Int
        get() = prefs.getInt("ballX", -1)
        set(v) = prefs.edit().putInt("ballX", v).apply()

    var ballY: Int
        get() = prefs.getInt("ballY", 400)
        set(v) = prefs.edit().putInt("ballY", v).apply()

    companion object {
        val TIMER_OPTIONS = listOf(0, 1, 5, 10, 15, 20, 30, 60)
        const val MAX_CHOICES = 6
    }
}
