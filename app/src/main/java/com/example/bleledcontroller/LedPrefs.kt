package com.example.bleledcontroller

import android.content.Context
import android.content.SharedPreferences

data class ZoneColorState(
    val r: Int,
    val g: Int,
    val b: Int,
    val brightness: Int
)

data class SavedLedState(
    val r: Int = 255,
    val g: Int = 255,
    val b: Int = 255,
    val brightness: Int = 100,
    val isOn: Boolean = true
)

class LedPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("e92_led_prefs", Context.MODE_PRIVATE)

    fun saveZone(zone: String, r: Int, g: Int, b: Int, brightness: Int) {
        val current = load(zone)
        prefs.edit()
            .putInt("zone_${zone}_r", r.coerceIn(0, 255))
            .putInt("zone_${zone}_g", g.coerceIn(0, 255))
            .putInt("zone_${zone}_b", b.coerceIn(0, 255))
            .putInt("zone_${zone}_bright", brightness.coerceIn(0, 100))
            .putBoolean("zone_${zone}_on", current.isOn)
            .apply()
    }

    fun loadZone(zone: String): ZoneColorState {
        // Single-device zones show the device's own saved state until the
        // zone itself has been operated at least once.
        val deviceId = when (zone) {
            "ambient_main", "ambient_upper", "eyeline", "angel_eye" -> zone
            else -> null
        }
        if (deviceId != null && !prefs.contains("zone_${zone}_bright")) {
            loadDeviceState(deviceId)?.let { return it }
        }
        val s = load(zone)
        return ZoneColorState(s.r, s.g, s.b, s.brightness)
    }

    // Per-device color/brightness. Zone saves are shared by design (the
    // interior zone covers main + upper + star mat), so restoring a device
    // from its zone made separately adjusted devices snap back to the same
    // brightness. Device state, once saved, wins over the zone state.
    fun saveDeviceState(deviceId: String, r: Int, g: Int, b: Int, brightness: Int) {
        prefs.edit()
            .putInt("device_${deviceId}_r", r.coerceIn(0, 255))
            .putInt("device_${deviceId}_g", g.coerceIn(0, 255))
            .putInt("device_${deviceId}_b", b.coerceIn(0, 255))
            .putInt("device_${deviceId}_bright", brightness.coerceIn(0, 100))
            .apply()
    }

    fun loadDeviceState(deviceId: String): ZoneColorState? {
        if (!prefs.contains("device_${deviceId}_bright")) return null
        return ZoneColorState(
            r = prefs.getInt("device_${deviceId}_r", 255).coerceIn(0, 255),
            g = prefs.getInt("device_${deviceId}_g", 255).coerceIn(0, 255),
            b = prefs.getInt("device_${deviceId}_b", 255).coerceIn(0, 255),
            brightness = prefs.getInt("device_${deviceId}_bright", 100).coerceIn(0, 100)
        )
    }

    fun load(): SavedLedState = load("all")

    fun load(zone: String): SavedLedState {
        return SavedLedState(
            r = prefs.getInt("zone_${zone}_r", 255).coerceIn(0, 255),
            g = prefs.getInt("zone_${zone}_g", 255).coerceIn(0, 255),
            b = prefs.getInt("zone_${zone}_b", 255).coerceIn(0, 255),
            brightness = prefs.getInt("zone_${zone}_bright", 100).coerceIn(0, 100),
            isOn = prefs.getBoolean("zone_${zone}_on", true)
        )
    }

    fun saveZoneColor(zone: String, r: Int, g: Int, b: Int) {
        prefs.edit()
            .putInt("zone_${zone}_r", r.coerceIn(0, 255))
            .putInt("zone_${zone}_g", g.coerceIn(0, 255))
            .putInt("zone_${zone}_b", b.coerceIn(0, 255))
            .apply()
    }

    fun saveZoneBrightness(zone: String, brightness: Int) {
        prefs.edit()
            .putInt("zone_${zone}_bright", brightness.coerceIn(0, 100))
            .apply()
    }

    fun saveZonePower(zone: String, isOn: Boolean) {
        prefs.edit()
            .putBoolean("zone_${zone}_on", isOn)
            .apply()
    }

    fun saveDevicePower(deviceId: String, isOn: Boolean) {
        prefs.edit()
            .putBoolean("device_${deviceId}_on", isOn)
            .apply()
    }

    fun loadDevicePower(deviceId: String, defaultValue: Boolean): Boolean {
        return prefs.getBoolean("device_${deviceId}_on", defaultValue)
    }

    fun saveWelcomePattern(group: String, pattern: Int) {
        prefs.edit().putInt("welcome_pattern_$group", pattern.coerceIn(0, 5)).apply()
    }

    // Pattern indices: 0 none, 1 fade, 2 wave, 3 flow, 4 theater, 5 meteor.
    // All patterns run in the saved color and brightness; rainbow was removed.
    private fun migrateWelcomePatternsIfNeeded() {
        if (prefs.getBoolean("welcome_migrated_v76", false)) return
        fun map(old: Int): Int = when (old) {
            0 -> 0; 1 -> 1; 2 -> 1; 3 -> 2; 4 -> 3; 5 -> 4; else -> 1
        }
        val e = prefs.edit()
        listOf("welcome_pattern", "welcome_pattern_headlight", "welcome_pattern_interior").forEach { key ->
            if (prefs.contains(key)) e.putInt(key, map(prefs.getInt(key, 1)))
        }
        e.putBoolean("welcome_migrated_v76", true).apply()
    }

    fun loadWelcomePattern(group: String): Int {
        migrateWelcomePatternsIfNeeded()
        val fallback = prefs.getInt("welcome_pattern", 1)
        return prefs.getInt("welcome_pattern_$group", fallback).coerceIn(0, 5)
    }

    fun saveWelcomeDelaySeconds(seconds: Int) {
        prefs.edit().putInt("welcome_delay_seconds", seconds.coerceIn(0, 4)).apply()
    }

    fun loadWelcomeDelaySeconds(): Int = prefs.getInt("welcome_delay_seconds", 0).coerceIn(0, 4)

    fun saveCustomColor(slot: Int, r: Int, g: Int, b: Int, group: String = "headlight") {
        val idx = slot.coerceIn(0, 4)
        prefs.edit()
            .putInt("custom_${group}_${idx}_r", r.coerceIn(0, 255))
            .putInt("custom_${group}_${idx}_g", g.coerceIn(0, 255))
            .putInt("custom_${group}_${idx}_b", b.coerceIn(0, 255))
            .apply()
    }

    fun loadCustomColors(group: String = "headlight"): List<ZoneColorState> {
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
                r = prefs.getInt("custom_${group}_${idx}_r", prefs.getInt("custom_${idx}_r", def.r)).coerceIn(0, 255),
                g = prefs.getInt("custom_${group}_${idx}_g", prefs.getInt("custom_${idx}_g", def.g)).coerceIn(0, 255),
                b = prefs.getInt("custom_${group}_${idx}_b", prefs.getInt("custom_${idx}_b", def.b)).coerceIn(0, 255),
                brightness = loadSlotBrightness(idx, def.brightness, group)
            )
        }
    }

    fun saveSlotBrightness(slot: Int, brightness: Int, group: String = "headlight") {
        val idx = slot.coerceIn(0, 4)
        prefs.edit()
            .putInt("slot_bright_${group}_$idx", brightness.coerceIn(0, 100))
            .apply()
    }

    fun resetAll() {
        prefs.edit().clear().apply()
    }

    fun loadSlotBrightness(slot: Int, defaultValue: Int = 100, group: String = "headlight"): Int {
        val idx = slot.coerceIn(0, 4)
        return prefs.getInt("slot_bright_${group}_$idx", prefs.getInt("slot_bright_$idx", defaultValue)).coerceIn(0, 100)
    }
}
