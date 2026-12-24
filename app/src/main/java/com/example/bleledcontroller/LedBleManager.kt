package com.example.bleledcontroller

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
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
    private val seqCounter = AtomicInteger(0)

    private val _statuses = MutableStateFlow(
        LedDeviceSpec.TARGETS.associate { it.id to ConnState.DISCONNECTED }
    )
    val statuses: StateFlow> = _statuses

    private val _ledState = MutableStateFlow(prefs.load())
    val ledState: StateFlow<SavedLedState> = _ledState

    private var isScanning = false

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
            "interior" -> LedDeviceSpec.TARGETS.filter { it.id != "eyeline" && it.id != "angel_eye" }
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

    @SuppressLint("MissingPermission")
    fun startAutoConnect() {
        val scanner = adapter?.bluetoothLeScanner ?: return
        if (isScanning) return
        isScanning = true

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        scanner.startScan(null, settings, scanCallback)
        scope.launch {
            delay(12_000L)
            stopScan()
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!isScanning) return
        isScanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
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
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                charMap.remove(spec.id)
                gattMap.remove(spec.id)
                gatt.close()
                updateStatus(spec.id, ConnState.DISCONNECTED)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val targetChar = gatt.services
                .flatMap { it.characteristics }
                .firstOrNull { it.uuid == spec.writeCharUuid }

            if (targetChar != null) {
                charMap[spec.id] = targetChar
                updateStatus(spec.id, ConnState.CONNECTED)
                scope.launch {
                    spec.initCommands().forEach { cmd ->
                        writeRaw(spec, cmd)
                        delay(120)
                    }
                    // 再接続時に、そのゾーンの前回色・明るさ・電源状態を自動引き継ぎ
                    val saved: SavedLedState = prefs.load(zoneForSpec(spec))
                    val sr = scaleColor(saved.r, saved.brightness)
                    val sg = scaleColor(saved.g, saved.brightness)
                    val sb = scaleColor(saved.b, saved.brightness)
                    val powerOn: Boolean = saved.isOn
                    val restoreCmd = if (powerOn) {
                        spec.colorCommand(sr, sg, sb, nextSeq())
                    } else {
                        spec.powerCommand(false, sr, sg, sb, nextSeq())
                    }
                    writeRaw(spec, restoreCmd)
                }
            } else {
                updateStatus(spec.id, ConnState.DISCONNECTED)
            }
        }
    }

    fun setZoneColor(zone: String, r: Int, g: Int, b: Int, brightness: Int) {
        val sr = scaleColor(r, brightness)
        val sg = scaleColor(g, brightness)
        val sb = scaleColor(b, brightness)

        if (zone == "all") {
            listOf("all", "eyeline", "angel_eye", "interior").forEach { z ->
                prefs.saveZoneColor(z, r, g, b)
                prefs.saveZoneBrightness(z, brightness)
                prefs.saveZonePower(z, true)
            }
            _ledState.value = SavedLedState(r, g, b, brightness, true)
        } else {
            prefs.saveZoneColor(zone, r, g, b)
            prefs.saveZoneBrightness(zone, brightness)
            prefs.saveZonePower(zone, true)
        }

        val targets = specsForZone(zone)
        scope.launch {
            val seq = nextSeq()
            targets.forEach { spec ->
                writeRaw(spec, spec.colorCommand(sr, sg, sb, seq))
                delay(40)
            }
        }
    }

    fun setZonePower(zone: String, on: Boolean) {
        if (zone == "all") {
            listOf("all", "eyeline", "angel_eye", "interior").forEach { z ->
                prefs.saveZonePower(z, on)
            }
            _ledState.value = _ledState.value.copy(isOn = on)
        } else {
            prefs.saveZonePower(zone, on)
        }

        val targets = specsForZone(zone)
        scope.launch {
            val seq = nextSeq()
            targets.forEach { spec ->
                val saved = prefs.load(zoneForSpec(spec))
                val sr = scaleColor(saved.r, saved.brightness)
                val sg = scaleColor(saved.g, saved.brightness)
                val sb = scaleColor(saved.b, saved.brightness)
                writeRaw(spec, spec.powerCommand(on, sr, sg, sb, seq))
                delay(40)
            }
        }
    }

    fun setSinglePower(spec: LedDeviceSpec, on: Boolean) {
        val zone = zoneForSpec(spec)
        prefs.saveZonePower(zone, on)
        scope.launch {
            val saved = prefs.load(zone)
            val sr = scaleColor(saved.r, saved.brightness)
            val sg = scaleColor(saved.g, saved.brightness)
            val sb = scaleColor(saved.b, saved.brightness)
            writeRaw(spec, spec.powerCommand(on, sr, sg, sb, nextSeq()))
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeRaw(spec: LedDeviceSpec, payload: ByteArray) {
        val gatt = gattMap[spec.id] ?: return
        val characteristic = charMap[spec.id] ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                payload,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            )
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = payload
            @Suppress("DEPRECATION")
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }
    }

    @SuppressLint("MissingPermission")
    fun release() {
        stopScan()
        gattMap.values.forEach { runCatching { it.close() } }
        gattMap.clear()
        charMap.clear()
        scope.cancel()
    }
}
