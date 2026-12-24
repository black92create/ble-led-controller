package com.example.bleledcontroller

import android.content.Context

data class SavedLedState(
    val r: Int = 255,
    val g: Int = 220,
    val b: Int = 0,
    val brightness: Int = 100, // 0..100
    val isOn: Boolean = true
)

data class CustomColor(
    val r: Int,
    val g: Int,
    val b: Int
)

class LedPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ble_led_prefs", Context.MODE_PRIVATE)

    // 全体（互換用）
    fun load(): SavedLedState = loadZone("all")

    fun saveColor(r: Int, g: Int, b: Int) {
        saveZoneColor("all", r, g, b)
    }

    fun savePower(isOn: Boolean) {
        prefs.edit().putBoolean("is_on", isOn).apply()
    }

    // ゾーン別（"all", "eyeline", "angel_eye", "interior"）
    fun loadZone(zone: String): SavedLedState {
        return SavedLedState(
            r = prefs.getInt("${zone}_r", prefs.getInt("r", 255)),
            g = prefs.getInt("${zone}_g", prefs.getInt("g", 220)),
            b = prefs.getInt("${zone}_b", prefs.getInt("b", 0)),
            brightness = prefs.getInt("${zone}_brightness", 100),
            isOn = prefs.getBoolean("${zone}_is_on", prefs.getBoolean("is_on", true))
        )
    }

    fun saveZoneColor(zone: String, r: Int, g: Int, b: Int) {
        prefs.edit()
            .putInt("${zone}_r", r.coerceIn(0, 255))
            .putInt("${zone}_g", g.coerceIn(0, 255))
            .putInt("${zone}_b", b.coerceIn(0, 255))
            .apply()
    }

    fun saveZoneBrightness(zone: String, brightness: Int) {
        prefs.edit()
            .putInt("${zone}_brightness", brightness.coerceIn(0, 100))
            .apply()
    }

    fun saveZonePower(zone: String, isOn: Boolean) {
        prefs.edit().putBoolean("${zone}_is_on", isOn).apply()
    }

    fun loadCustomColors(): List<CustomColor> {
        val defaults = listOf(
            CustomColor(255, 220, 0),   // 黄
            CustomColor(255, 255, 255), // 白
            CustomColor(0, 200, 255),   // アイスブルー
            CustomColor(255, 0, 0),     // 赤
            CustomColor(180, 0, 255)    // 紫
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
