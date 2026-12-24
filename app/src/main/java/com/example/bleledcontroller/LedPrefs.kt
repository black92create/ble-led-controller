package com.example.bleledcontroller

import android.content.Context

data class SavedLedState(
    val r: Int = 255,
    val g: Int = 220,
    val b: Int = 0, // 内装基調色の黄色デフォルト
    val isOn: Boolean = true
)

data class CustomColor(
    val r: Int,
    val g: Int,
    val b: Int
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

    fun loadCustomColors(): List<CustomColor> {
        val defaults = listOf(
            CustomColor(255, 220, 0),   // スロット1: 黄
            CustomColor(255, 255, 255), // スロット2: 白
            CustomColor(0, 200, 255),   // スロット3: 水色
            CustomColor(255, 0, 0),     // スロット4: 赤
            CustomColor(180, 0, 255)    // スロット5: 紫
        )
        return (0 until 5).map { index ->
            val def = defaults[index]
            CustomColor(
                r = prefs.getInt("custom_${index}_r", def.r),
                g = prefs.getInt("custom_${index}_g", def.g),
                b = prefs.getInt("custom_${index}_b", def.b)
            )
        }
    }

    fun saveCustomColor(index: Int, r: Int, g: Int, b: Int) {
        if (index !in 0 until 5) return
        prefs.edit()
            .putInt("custom_${index}_r", r.coerceIn(0, 255))
            .putInt("custom_${index}_g", g.coerceIn(0, 255))
            .putInt("custom_${index}_b", b.coerceIn(0, 255))
            .apply()
    }
}
