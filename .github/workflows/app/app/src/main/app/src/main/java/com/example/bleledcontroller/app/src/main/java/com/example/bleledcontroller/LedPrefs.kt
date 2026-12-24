package com.example.bleledcontroller

import android.content.Context

data class SavedLedState(
    val r: Int = 255,
    val g: Int = 220,
    val b: Int = 0, // 内装基調色の黄色デフォルト
    val isOn: Boolean = true
)

class LedPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ble_led_prefs", Context.MODE_PRIVATE)

    fun load(): SavedLedState {
        return SavedLedState(
            r = prefs.getInt("r", 255),
            g = prefs.getInt("g", 220),
            b = prefs.getInt("b", 0),
            isOn = prefs.getBoolean("is_on", true)
        )
    }

    fun saveColor(r: Int, g: Int, b: Int) {
        prefs.edit()
            .putInt("r", r.coerceIn(0, 255))
            .putInt("g", g.coerceIn(0, 255))
            .putInt("b", b.coerceIn(0, 255))
            .apply()
    }

    fun savePower(isOn: Boolean) {
        prefs.edit().putBoolean("is_on", isOn).apply()
    }
}
