package com.example.bleledcontroller

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class ConnState { DISCONNECTED, CONNECTING, CONNECTED }

class LedBleManager(
    private val context: Context,
    private val prefs: LedPrefs
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager.adapter

    private val gattMap = ConcurrentHashMap<String, BluetoothGatt>()
    private val charMap = ConcurrentHashMap<String, BluetoothGattCharacteristic>()
    private val writeMutexMap = ConcurrentHashMap<String, Mutex>()
    private val seqCounter = AtomicInteger(0)
    private val welcomePlayed = ConcurrentHashMap.newKeySet<String>()

    private val _statuses = MutableStateFlow(
        LedDeviceSpec.TARGETS.associate { it.id to ConnState.DISCONNECTED }
    )
    val statuses: StateFlow<Map<String, ConnState>> = _statuses

    private val _ledState = MutableStateFlow(prefs.load())
    val ledState: StateFlow<SavedLedState> = _ledState

    private var isScanning = false
    private var scanStopJob: Job? = null
    private var retryJob: Job? = null
    private var retryAttempt = 0

    private val retryDelaysMs = listOf(5_000L, 10_000L, 20_000L, 30_000L)

    private fun mutexFor(deviceId: String): Mutex =
        writeMutexMap.computeIfAbsent(deviceId) { Mutex() }

    private fun zoneForSpec(spec: LedDeviceSpec): String {
        return when (spec.id) {
            "eyeline" -> "eyeline"
            "angel_eye" -> "angel_eye"
            else -> "interior"
        }
    }

    private fun specsForZone(zone: String): List<LedDeviceSpec> {
        return when (zone) {
            "eyeline" -> LedDeviceSpec.TARGETS.filter { it.id == "eyeline" }
            "angel_eye" -> LedDeviceSpec.TARGETS.filter { it.id == "angel_eye" }
            "headlight" -> LedDeviceSpec.TARGETS.filter { it.id == "eyeline" || it.id == "angel_eye" }
            "interior" -> LedDeviceSpec.TARGETS.filter { it.id != "eyeline" && it.id != "angel_eye" }
            "ambient_upper" -> LedDeviceSpec.TARGETS.filter { it.id == "ambient_upper" }
            "ambient_main" -> LedDeviceSpec.TARGETS.filter { it.id == "ambient_main" }
            "ambient_pair" -> LedDeviceSpec.TARGETS.filter { it.id == "ambient_main" || it.id == "ambient_upper" }
            else -> LedDeviceSpec.TARGETS
        }
    }

    private fun scaleColor(value: Int, brightness: Int): Int {
        return ((value.coerceIn(0, 255) * brightness.coerceIn(0, 100)) / 100).coerceIn(0, 255)
    }

    private fun nextSeq(): Int = seqCounter.incrementAndGet() and 0xFF

    private fun updateStatus(id: String, state: ConnState) {
        _statuses.update { it + (id to state) }
    }

    private fun loadSavedForSpec(spec: LedDeviceSpec): SavedLedState {
        val zoneState = prefs.load(zoneForSpec(spec))
        // Per-device state wins over the shared zone state, so the interior
        // main and the upper strip keep their own color/brightness even
        // though both belong to the "interior" zone.
        val deviceState = prefs.loadDeviceState(spec.id)
        val base = if (deviceState != null) {
            zoneState.copy(
                r = deviceState.r,
                g = deviceState.g,
                b = deviceState.b,
                brightness = deviceState.brightness
            )
        } else {
            zoneState
        }
        return base.copy(isOn = prefs.loadDevicePower(spec.id, zoneState.isOn))
    }


        


    private fun saveDevicePowerIndividual(spec: LedDeviceSpec, on: Boolean) {
        prefs.saveDevicePower(spec.id, on)
    }

    private fun saveDeviceColorIndividual(spec: LedDeviceSpec, r: Int, g: Int, b: Int, brightness: Int, isOn: Boolean) {
        // Save per device only. Writing the shared zone here made the
        // interior main and the upper strip overwrite each other's saved
        // brightness, because both map to the "interior" zone.
        prefs.saveDevicePower(spec.id, isOn)
        prefs.saveDeviceState(spec.id, r, g, b, brightness)
    }

    private fun isStarlightSpec(spec: LedDeviceSpec): Boolean {
        val byFlag = runCatching {
            val field = spec.javaClass.getDeclaredField("requiresResponse")
            field.isAccessible = true
            field.getBoolean(spec)
        }.getOrDefault(false)
        return byFlag ||
            spec.id.contains("star", ignoreCase = true) ||
            spec.nameKeyword.contains("star", ignoreCase = true)
    }

    @SuppressLint("MissingPermission")
    fun startAutoConnect(resetRetry: Boolean = true) {
        if (resetRetry) {
            retryAttempt = 0
            retryJob?.cancel()
            cleanupStaleConnectingGatts()
        }
        val scanner = adapter?.bluetoothLeScanner ?: run {
            scheduleRetryIfNeeded()
            return
        }
        if (isScanning) return

        isScanning = true
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        runCatching {
            scanner.startScan(null, settings, scanCallback)
        }.onFailure {
            isScanning = false
            scheduleRetryIfNeeded()
            return
        }

        scanStopJob?.cancel()
        scanStopJob = scope.launch {
            delay(12_000L)
            stopScanInternal(scheduleRetry = true)
        }
    }

    @SuppressLint("MissingPermission")
    private fun cleanupStaleConnectingGatts() {
        val current = _statuses.value
        current.filterValues { it == ConnState.CONNECTING }.keys.forEach { id ->
            charMap.remove(id)
            gattMap.remove(id)?.let { gatt ->
                runCatching { gatt.disconnect() }
                runCatching { gatt.close() }
            }
            updateStatus(id, ConnState.DISCONNECTED)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        retryJob?.cancel()
        stopScanInternal(scheduleRetry = false)
    }

    @SuppressLint("MissingPermission")
    private fun stopScanInternal(scheduleRetry: Boolean) {
        scanStopJob?.cancel()
        if (isScanning) {
            isScanning = false
            runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        }
        if (scheduleRetry) {
            scheduleRetryIfNeeded()
        }
    }

    private fun scheduleRetryIfNeeded() {
        val hasDisconnected = _statuses.value.values.any { it != ConnState.CONNECTED }
        if (!hasDisconnected) {
            retryAttempt = 0
            return
        }
        if (retryJob?.isActive == true) return

        val delayMs = retryDelaysMs[retryAttempt.coerceAtMost(retryDelaysMs.lastIndex)]
        retryAttempt++

        retryJob = scope.launch {
            delay(delayMs)
            if (_statuses.value.values.any { it != ConnState.CONNECTED }) {
                cleanupStaleConnectingGatts()
                startAutoConnect(resetRetry = false)
            }
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val name = result.scanRecord?.deviceName ?: device.name ?: return

            val matched = LedDeviceSpec.TARGETS.firstOrNull { spec ->
                name.contains(spec.nameKeyword, ignoreCase = true)
            } ?: return

            if (_statuses.value[matched.id] != ConnState.DISCONNECTED) return

            updateStatus(matched.id, ConnState.CONNECTING)
            val gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, false, createGattCallback(matched), BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(context, false, createGattCallback(matched))
            }
            gattMap[matched.id] = gatt
        }
    }

    private fun createGattCallback(spec: LedDeviceSpec) = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                runCatching { gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                charMap.remove(spec.id)
                gattMap.remove(spec.id)
                runCatching { gatt.close() }
                updateStatus(spec.id, ConnState.DISCONNECTED)
                scheduleRetryIfNeeded()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                updateStatus(spec.id, ConnState.DISCONNECTED)
                scheduleRetryIfNeeded()
                return
            }
            val targetChar = gatt.services
                .flatMap { it.characteristics }
                .firstOrNull { it.uuid == spec.writeCharUuid }

            if (targetChar != null) {
                charMap[spec.id] = targetChar
                updateStatus(spec.id, ConnState.CONNECTED)
                retryAttempt = 0

                scope.launch {
                    spec.initCommands().forEach { cmd ->
                        writeRaw(spec, cmd)
                        delay(120)
                    }
                    val saved = loadSavedForSpec(spec)
                    val sr = scaleColor(saved.r, saved.brightness)
                    val sg = scaleColor(saved.g, saved.brightness)
                    val sb = scaleColor(saved.b, saved.brightness)
                    if (saved.isOn) {
                        // Override the built-in white opening with the saved color right away.
                        applyColorBrightness(spec, saved.r, saved.g, saved.b, saved.brightness)
                        if (spec.id != "eyeline" && spec.id != "angel_eye") {
                            val waitMs = prefs.loadWelcomeDelaySeconds() * 1000L
                            var waited = 0L
                            while (waited < waitMs) {
                                delay(300)
                                waited += 300
                                writeColorAll(spec, saved.r, saved.g, saved.b)
                            }
                        }
                        // Welcome sequence in the previously saved color.
                        when (prefs.loadWelcomePattern(if (spec.id == "eyeline" || spec.id == "angel_eye") "headlight" else "interior")) {
                            1 -> { // Fade: smooth RGB rise (float scaling, hue preserved)
                                writeRaw(spec, spec.brightnessCommand(100, nextSeq()))
                                (1..36).map { i -> 100.0 * (1 - kotlin.math.cos(Math.PI * i / 36)) / 2 }.forEach { pct ->
                                    writeColorAll(spec, scaledOnce(saved.r, saved.brightness, pct), scaledOnce(saved.g, saved.brightness, pct), scaledOnce(saved.b, saved.brightness, pct))
                                    delay(60)
                                }
                            }
                            4 -> { // Theater: rise to 5%, hold, then a long slow rise. RGB float scaling.
                                writeRaw(spec, spec.brightnessCommand(100, nextSeq()))
                                (1..16).map { i -> 5.0 * (1 - kotlin.math.cos(Math.PI * i / 16)) / 2 }.forEach { pct ->
                                    writeColorAll(spec, scaledOnce(saved.r, saved.brightness, pct), scaledOnce(saved.g, saved.brightness, pct), scaledOnce(saved.b, saved.brightness, pct))
                                    delay(50)
                                }
                                delay(700)
                                (1..64).map { i -> 5.0 + 95.0 * (1 - kotlin.math.cos(Math.PI * i / 64)) / 2 }.forEach { pct ->
                                    writeColorAll(spec, scaledOnce(saved.r, saved.brightness, pct), scaledOnce(saved.g, saved.brightness, pct), scaledOnce(saved.b, saved.brightness, pct))
                                    delay(55)
                                }
                            }
                                                        5 -> { // Meteor: vendor tail modes (main), native flow (upper), sharp pulses (others)
                                when (spec.id) {
                                    "ambient_main" -> {
                                        val fwd = tailModeFor(saved.r, saved.g, saved.b)
                                        writeRaw(spec, speedFrame())
                                        writeRaw(spec, byteArrayOf(0x7B, 0xFF.toByte(), 0x03, fwd.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xBF.toByte()))
                                        delay(2500)
                                        writeRaw(spec, byteArrayOf(0x7B, 0xFF.toByte(), 0x03, (fwd + 1).toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xBF.toByte()))
                                        delay(2500)
                                    }
                                    "ambient_upper" -> {
                                        writeColorAll(spec, saved.r, saved.g, saved.b)
                                        writeRaw(spec, "<0400>".toByteArray(Charsets.US_ASCII))
                                        writeColorAll(spec, saved.r, saved.g, saved.b)
                                        delay(400)
                                        writeRaw(spec, "<3001>".toByteArray(Charsets.US_ASCII))
                                        delay(4600)
                                    }
                                    else -> {
                                        val order = if (spec.id == "eyeline" || spec.id == "angel_eye") listOf("angel_eye", "eyeline") else listOf("star_mat")
                                        delay(order.indexOf(spec.id).coerceAtLeast(0) * 600L)
                                        repeat(3) {
                                            writeColorAll(spec, scaledOnce(saved.r, saved.brightness, 100.0), scaledOnce(saved.g, saved.brightness, 100.0), scaledOnce(saved.b, saved.brightness, 100.0))
                                            delay(150)
                                            writeColorAll(spec, 0, 0, 0)
                                            delay(300)
                                        }
                                        delay(3400)
                                    }
                                }
                            }
3 -> { // Flow: systems light up in sequence, as if connecting
                                if (spec.id == "ambient_upper") {
                                    // Real flowing mode captured from the vendor app: <3001>.
                                    // Let it run, then the restore below returns to saved color.
                                    writeRaw(spec, spec.colorCommand(sr, sg, sb, nextSeq()))
                                    writeRaw(spec, "<0400>".toByteArray(Charsets.US_ASCII))
                            writeRaw(spec, spec.colorCommand(sr, sg, sb, nextSeq()))
                            delay(400)
                            writeRaw(spec, "<3001>".toByteArray(Charsets.US_ASCII))
                                    delay(6500)
                                }
                                if (spec.id == "ambient_main") {
                                    // Vendor mode 25 (forward red tail) captured via HCI:
                                    // 7B FF 03 19 FF FF FF FF BF. Restore below returns to saved color.
                                    writeRaw(spec, speedFrame())
                                    writeRaw(spec, byteArrayOf(0x7B, 0xFF.toByte(), 0x03, tailModeFor(saved.r, saved.g, saved.b).toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xBF.toByte()))
                                    delay(6500)
                                }
                                val order = if (spec.id == "eyeline" || spec.id == "angel_eye") {
                                    listOf("angel_eye", "eyeline")
                                } else {
                                    listOf("ambient_main", "ambient_upper", "star_mat")
                                }
                                val index = if (spec.id == "ambient_upper" || spec.id == "ambient_main") -1 else order.indexOf(spec.id)
                                if (index >= 0) {
                                    writeRaw(spec, spec.colorCommand(0, 0, 0, nextSeq()))
                                    delay(index * 380L)
                                }
                                val steps = if (index >= 0) listOf(15, 45, 75, 100) else emptyList()
                                steps.forEach { percent ->
                                    writeRaw(spec, spec.colorCommand(
                                        scaleColor(sr, percent),
                                        scaleColor(sg, percent),
                                        scaleColor(sb, percent),
                                        nextSeq()
                                    ))
                                    delay(70)
                                }
                            }
                            2 -> { // Wave: RGB float scaling between 20% and 100%
                                writeRaw(spec, spec.brightnessCommand(100, nextSeq()))
                                (0..40).map { i -> 60.0 - 40.0 * kotlin.math.cos(2 * Math.PI * i / 20) }.forEach { pct ->
                                    writeColorAll(spec, scaledOnce(saved.r, saved.brightness, pct), scaledOnce(saved.g, saved.brightness, pct), scaledOnce(saved.b, saved.brightness, pct))
                                    delay(70)
                                }
                            }
                        }
                    }
                    if (saved.isOn) {
                        applyColorBrightness(spec, saved.r, saved.g, saved.b, saved.brightness)
                    } else {
                        writeRaw(spec, spec.powerCommand(false, sr, sg, sb, nextSeq()))
                    }
                }
            } else {
                updateStatus(spec.id, ConnState.DISCONNECTED)
                scheduleRetryIfNeeded()
            }
        }
    }



    // Vendor "tail" modes have fixed colors: 25 red, 27 green, 29 blue,
    // 31 yellow, 33 cyan, 35 purple (pairs of forward/reverse per color).
    // White uses 23 (colorful tail). Pick the closest one to the saved color.
    private fun tailModeFor(r: Int, g: Int, b: Int): Int {
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        if (maxC - minC < 40) return 23 // white / near-white -> colorful tail
        return when {
            r > 150 && g > 150 && b < 120 -> 31 // yellow
            g > 150 && b > 150 && r < 120 -> 33 // cyan
            r > 150 && b > 150 && g < 120 -> 35 // purple / magenta
            r >= g && r >= b -> 25 // red
            g >= r && g >= b -> 27 // green
            else -> 29 // blue
        }
    }

    fun playWelcomeNow() {
        LedDeviceSpec.TARGETS.forEach { spec ->
            if (_statuses.value[spec.id] != ConnState.CONNECTED) return@forEach
            scope.launch {
                val saved = loadSavedForSpec(spec)
                if (!saved.isOn) return@launch
                val sr = scaleColor(saved.r, saved.brightness)
                val sg = scaleColor(saved.g, saved.brightness)
                val sb = scaleColor(saved.b, saved.brightness)
                val group = if (spec.id == "eyeline" || spec.id == "angel_eye") "headlight" else "interior"
                when (prefs.loadWelcomePattern(group)) {
                    1 -> {
                        writeRaw(spec, spec.brightnessCommand(100, nextSeq()))
                        (1..36).map { j -> 100.0 * (1 - kotlin.math.cos(Math.PI * j / 36)) / 2 }.forEach { pct ->
                            writeColorAll(spec, scaledOnce(saved.r, saved.brightness, pct), scaledOnce(saved.g, saved.brightness, pct), scaledOnce(saved.b, saved.brightness, pct))
                            delay(60)
                        }
                    }
                    2 -> {
                        writeRaw(spec, spec.brightnessCommand(100, nextSeq()))
                        (0..40).map { j -> 60.0 - 40.0 * kotlin.math.cos(2 * Math.PI * j / 20) }.forEach { pct ->
                            writeColorAll(spec, scaledOnce(saved.r, saved.brightness, pct), scaledOnce(saved.g, saved.brightness, pct), scaledOnce(saved.b, saved.brightness, pct))
                            delay(70)
                        }
                    }
                    4 -> {
                        // Theater: rise to 5%, hold, then a long slow rise.
                        writeRaw(spec, spec.brightnessCommand(100, nextSeq()))
                        (1..16).map { j -> 5.0 * (1 - kotlin.math.cos(Math.PI * j / 16)) / 2 }.forEach { pct ->
                            writeColorAll(spec, scaledOnce(saved.r, saved.brightness, pct), scaledOnce(saved.g, saved.brightness, pct), scaledOnce(saved.b, saved.brightness, pct))
                            delay(50)
                        }
                        delay(700)
                        (1..64).map { j -> 5.0 + 95.0 * (1 - kotlin.math.cos(Math.PI * j / 64)) / 2 }.forEach { pct ->
                            writeColorAll(spec, scaledOnce(saved.r, saved.brightness, pct), scaledOnce(saved.g, saved.brightness, pct), scaledOnce(saved.b, saved.brightness, pct))
                            delay(55)
                        }
                    }
                    5 -> {
                        // Meteor: vendor tail modes (main), native flow (upper), sharp pulses (others)
                        when (spec.id) {
                            "ambient_main" -> {
                                writeRaw(spec, speedFrame())
                                val fwd = tailModeFor(saved.r, saved.g, saved.b)
                                writeRaw(spec, byteArrayOf(0x7B, 0xFF.toByte(), 0x03, fwd.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xBF.toByte()))
                                delay(2500)
                                writeRaw(spec, byteArrayOf(0x7B, 0xFF.toByte(), 0x03, (fwd + 1).toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xBF.toByte()))
                                delay(2500)
                            }
                            "ambient_upper" -> {
                                writeRaw(spec, spec.brightnessCommand(saved.brightness, nextSeq()))
                                writeColorAll(spec, saved.r, saved.g, saved.b)
                                writeRaw(spec, "<0400>".toByteArray(Charsets.US_ASCII))
                                writeColorAll(spec, saved.r, saved.g, saved.b)
                                delay(400)
                                writeRaw(spec, "<3001>".toByteArray(Charsets.US_ASCII))
                                delay(4600)
                            }
                            else -> {
                                val order = if (group == "headlight") listOf("angel_eye", "eyeline") else listOf("star_mat")
                                delay(order.indexOf(spec.id).coerceAtLeast(0) * 600L)
                                repeat(3) {
                                    writeColorAll(spec, scaledOnce(saved.r, saved.brightness, 100.0), scaledOnce(saved.g, saved.brightness, 100.0), scaledOnce(saved.b, saved.brightness, 100.0))
                                    delay(150)
                                    writeColorAll(spec, 0, 0, 0)
                                    delay(300)
                                }
                                delay(3400)
                            }
                        }
                    }
                    3 -> {
                        if (spec.id == "ambient_upper") {
                            writeRaw(spec, "<0400>".toByteArray(Charsets.US_ASCII))
                            writeRaw(spec, spec.colorCommand(sr, sg, sb, nextSeq()))
                            delay(400)
                            writeRaw(spec, "<3001>".toByteArray(Charsets.US_ASCII))
                            delay(6500)
                        }
                        if (spec.id == "ambient_main") {
                            writeRaw(spec, speedFrame())
                            writeRaw(spec, byteArrayOf(0x7B, 0xFF.toByte(), 0x03, tailModeFor(saved.r, saved.g, saved.b).toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xBF.toByte()))
                            delay(6500)
                        }
                        val order = if (group == "headlight") listOf("angel_eye", "eyeline") else listOf("ambient_main", "ambient_upper", "star_mat")
                        val index = if (spec.id == "ambient_upper" || spec.id == "ambient_main") -1 else order.indexOf(spec.id)
                        if (index >= 0) {
                            writeRaw(spec, spec.colorCommand(0, 0, 0, nextSeq()))
                            delay(index * 380L)
                            listOf(15, 45, 75, 100).forEach { percent ->
                                writeRaw(spec, spec.colorCommand(scaleColor(sr, percent), scaleColor(sg, percent), scaleColor(sb, percent), nextSeq()))
                                delay(70)
                            }
                        }
                    }
                    else -> writeRaw(spec, spec.colorCommand(sr, sg, sb, nextSeq()))
                }
                applyColorBrightness(spec, saved.r, saved.g, saved.b, saved.brightness)
            }
        }
    }

    fun setZoneColor(zone: String, r: Int, g: Int, b: Int, brightness: Int) {
        val sr = scaleColor(r, brightness)
        val sg = scaleColor(g, brightness)
        val sb = scaleColor(b, brightness)

        val targets = specsForZone(zone)
        if (zone == "headlight") {
            listOf("angel_eye", "eyeline").forEach { z ->
                prefs.saveZoneColor(z, r, g, b)
                prefs.saveZoneBrightness(z, brightness)
                prefs.saveZonePower(z, true)
            }
            targets.forEach { spec ->
                saveDeviceColorIndividual(spec, r, g, b, brightness, isOn = true)
            }
        }
        if (zone == "all") {
            listOf("eyeline", "angel_eye", "headlight", "interior", "ambient_upper").forEach { z ->
                prefs.saveZoneColor(z, r, g, b)
                prefs.saveZoneBrightness(z, brightness)
                prefs.saveZonePower(z, true)
            }
            targets.forEach { spec ->
                saveDeviceColorIndividual(spec, r, g, b, brightness, isOn = true)
            }
            _ledState.value = SavedLedState(r, g, b, brightness, true)
        } else {
            prefs.saveZoneColor(zone, r, g, b)
            prefs.saveZoneBrightness(zone, brightness)
            prefs.saveZonePower(zone, true)
            if (zone == "interior") {
                prefs.saveZoneColor("ambient_upper", r, g, b)
                prefs.saveZoneBrightness("ambient_upper", brightness)
                prefs.saveZonePower("ambient_upper", true)
            }
            if (zone == "ambient_pair") {
                // Keep the shared interior saves in sync so restore and the
                // photo overlay (which read the interior zone) stay correct.
                prefs.saveZoneColor("interior", r, g, b)
                prefs.saveZoneBrightness("interior", brightness)
                prefs.saveZonePower("interior", true)
                prefs.saveZoneColor("ambient_upper", r, g, b)
                prefs.saveZoneBrightness("ambient_upper", brightness)
                prefs.saveZonePower("ambient_upper", true)
            }
            targets.forEach { spec ->
                saveDeviceColorIndividual(spec, r, g, b, brightness, isOn = true)
            }
        }

        scope.launch {
            val seq = nextSeq()
            targets.forEach { spec ->
                applyColorBrightness(spec, r, g, b, brightness)
                delay(if (isStarlightSpec(spec)) 120 else 40)
            }
        }
    }

    // Apply a color at a brightness. IMPORTANT: on the LED LAMP family the
    // vendor app conveys brightness ONLY by scaling the color frame's RGB
    // (proven by the 2026-12-26 brightness-drag capture: 200+ scaled color
    // frames, no brightness register writes). The 7B FF 01 20 register does
    // not dim the light, so restores that sent an unscaled color plus that
    // register left the light at MAX. Other families have real brightness
    // commands and keep the unscaled color + brightness command pair.
    private suspend fun applyColorBrightness(spec: LedDeviceSpec, r: Int, g: Int, b: Int, brightness: Int) {
        if (spec.protocol == LedProtocol.LED_DMX_CAR) {
            writeColorAll(spec, scaleColor(r, brightness), scaleColor(g, brightness), scaleColor(b, brightness))
        } else {
            writeColorAll(spec, r, g, b)
            delay(30)
            writeRaw(spec, spec.brightnessCommand(brightness, nextSeq()))
        }
    }

    // Vendor speed frame for dynamic modes (7B FF 02 40 ..., speed 64).
    // The tail modes only move while a speed is set on the module; the
    // vendor session that showed the flowing tail had this set beforehand.
    private fun speedFrame(): ByteArray =
        byteArrayOf(0x7B, 0xFF.toByte(), 0x02, 0x40, 0xFF.toByte(), 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xBF.toByte())

    // One-shot float scaling with rounding. Scaling in two integer steps
    // truncated the weaker channel to 0 at low light (purple turned blue);
    // computing the final value in one float step keeps the hue intact.
    private fun scaledOnce(value: Int, brightness: Int, percent: Double): Int {
        return kotlin.math.round(value * brightness / 100.0 * percent / 100.0).toInt().coerceIn(0, 255)
    }

    // Solid-color send. For the interior main unit, the same color is also
    // sent to output channels 1 and 2 (foot lights etc.), which otherwise
    // keep their previous color.
    private suspend fun writeColorAll(spec: LedDeviceSpec, r: Int, g: Int, b: Int) {
        // NOTE: a 3-channel send (bytes 0/1/2) was tried in 7.9 for the foot
        // lights, but it broke brightness restore (stuck at MAX) and the
        // vendor tail modes. Reverted to the single proven frame until a
        // dedicated foot-light capture identifies the real frame.
        writeRaw(spec, spec.colorCommand(r, g, b, nextSeq()))
    }

    // Register or cancel the built-in (vendor) welcome on LED LAMP family devices.
    fun setVendorWelcome(register: Boolean) {
        scope.launch {
            LedDeviceSpec.TARGETS.forEach { spec ->
                val cmd = spec.welcomeRegisterCommand(register) ?: return@forEach
                if (_statuses.value[spec.id] == ConnState.CONNECTED) {
                    writeRaw(spec, cmd)
                    delay(60)
                }
            }
        }
    }

    fun setZonePower(zone: String, on: Boolean) {
        val targets = specsForZone(zone)
        if (zone == "all") {
            listOf("eyeline", "angel_eye", "headlight", "interior", "ambient_upper").forEach { z ->
                prefs.saveZonePower(z, on)
            }
            targets.forEach { spec ->
                saveDevicePowerIndividual(spec, on)
            }
            _ledState.value = _ledState.value.copy(isOn = on)
        } else {
            prefs.saveZonePower(zone, on)
            if (zone == "interior") prefs.saveZonePower("ambient_upper", on)
            targets.forEach { spec ->
                saveDevicePowerIndividual(spec, on)
            }
        }

        scope.launch {
            val seq = nextSeq()
            targets.forEach { spec ->
                val saved = loadSavedForSpec(spec)
                val sr = scaleColor(saved.r, saved.brightness)
                val sg = scaleColor(saved.g, saved.brightness)
                val sb = scaleColor(saved.b, saved.brightness)
                if (spec.protocol == LedProtocol.ATW_PDL) {
                    writeRaw(spec, spec.powerCommand(on, sr, sg, sb, seq))
                } else if (on) {
                    writeColorAll(spec, sr, sg, sb)
                } else {
                    writeColorAll(spec, 0, 0, 0)
                }
                delay(if (isStarlightSpec(spec)) 120 else 40)
            }
        }
    }

    fun setSinglePower(spec: LedDeviceSpec, on: Boolean) {
        saveDevicePowerIndividual(spec, on)
        scope.launch {
            val saved = loadSavedForSpec(spec)
            val sr = scaleColor(saved.r, saved.brightness)
            val sg = scaleColor(saved.g, saved.brightness)
            val sb = scaleColor(saved.b, saved.brightness)
            if (spec.protocol == LedProtocol.ATW_PDL) {
                writeRaw(spec, spec.powerCommand(on, sr, sg, sb, nextSeq()))
            } else if (on) {
                writeColorAll(spec, sr, sg, sb)
            } else {
                writeColorAll(spec, 0, 0, 0)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeRaw(spec: LedDeviceSpec, payload: ByteArray) {
        val gatt = gattMap[spec.id] ?: return
        val characteristic = charMap[spec.id] ?: return
        val requiresResponse = isStarlightSpec(spec)
        val writeType = if (requiresResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }

        mutexFor(spec.id).withLock {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(characteristic, payload, writeType)
            } else {
                @Suppress("DEPRECATION")
                characteristic.value = payload
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            }
            if (requiresResponse) {
                delay(100)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun release() {
        retryJob?.cancel()
        scanStopJob?.cancel()
        stopScan()
        gattMap.values.forEach { runCatching { it.close() } }
        gattMap.clear()
        charMap.clear()
        writeMutexMap.clear()
        scope.cancel()
    }
}
