package com.example.bleledcontroller

import android.content.Context
import android.content.SharedPreferences

data class ZoneColorState(
    val r: Int,
    val g: Int,
    val b: Int,
    val brightness: Int
)

class LedPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("e92_led_prefs", Context.MODE_PRIVATE)

    fun saveZone(zone: String, r: Int, g: Int, b: Int, brightness: Int) {
        prefs.edit()
            .putInt("zone_${zone}_r", r.coerceIn(0, 255))
            .putInt("zone_${zone}_g", g.coerceIn(0, 255))
            .putInt("zone_${zone}_b", b.coerceIn(0, 255))
            .putInt("zone_${zone}_bright", brightness.coerceIn(0, 100))
            .apply()
    }

    fun loadZone(zone: String): ZoneColorState {
        return ZoneColorState(
            r = prefs.getInt("zone_${zone}_r", 255).coerceIn(0, 255),
            g = prefs.getInt("zone_${zone}_g", 255).coerceIn(0, 255),
            b = prefs.getInt("zone_${zone}_b", 255).coerceIn(0, 255),
            brightness = prefs.getInt("zone_${zone}_bright", 100).coerceIn(0, 100)
        )
    }

    fun saveCustomColor(slot: Int, r: Int, g: Int, b: Int) {
        val idx = slot.coerceIn(0, 4)
        prefs.edit()
            .putInt("custom_${idx}_r", r.coerceIn(0, 255))
            .putInt("custom_${idx}_g", g.coerceIn(0, 255))
            .putInt("custom_${idx}_b", b.coerceIn(0, 255))
            .apply()
    }

    fun loadCustomColors(): List<ZoneColorState> {
        val defaults = listOf(
            ZoneColorState(255, 255, 255, 100),
            ZoneColorState(255, 165, 0, 100),
            ZoneColorState(180, 0, 255, 100),
            ZoneColorState(0, 210, 255, 100),
            ZoneColorState(255, 0, 0, 100)
        )
        return (0 until 5).map { idx ->
            val def = defaults[idx]
            ZoneColorState(
                r = prefs.getInt("custom_${idx}_r", def.r).coerceIn(0, 255),
                g = prefs.getInt("custom_${idx}_g", def.g).coerceIn(0, 255),
                b = prefs.getInt("custom_${idx}_b", def.b).coerceIn(0, 255),
                brightness = loadSlotBrightness(idx, def.brightness)
            )
        }
    }

    fun saveSlotBrightness(slot: Int, brightness: Int) {
        val idx = slot.coerceIn(0, 4)
        prefs.edit()
            .putInt("slot_bright_$idx", brightness.coerceIn(0, 100))
            .apply()
    }

    fun loadSlotBrightness(slot: Int, defaultValue: Int = 100): Int {
        val idx = slot.coerceIn(0, 4)
        return prefs.getInt("slot_bright_$idx", defaultValue).coerceIn(0, 100)
    }
}
