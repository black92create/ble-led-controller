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
    val statuses: StateFlow<Map<String, ConnState>
> = _statuses



    private val _ledState = MutableStateFlow(prefs.load())
    val ledState: StateFlow<SavedLedState> = _ledState

    private var isScanning = false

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

    @SuppressLint("MissingPermission")
    fun startAutoConnect() {
        val scanner = adapter?.bluetoothLeScanner ?: return
        if (isScanning) return
        isScanning = true
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, scanCallback)
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!isScanning) return
        isScanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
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
                    val saved = _ledState.value
                    val restoreCmd = if (saved.isOn) {
                        spec.colorCommand(saved.r, saved.g, saved.b, nextSeq())
                    } else {
                        spec.powerCommand(false, saved.r, saved.g, saved.b, nextSeq())
                    }
                    writeRaw(spec, restoreCmd)
                }
            } else {
                updateStatus(spec.id, ConnState.DISCONNECTED)
            }
        }
    }

    fun setAllColor(r: Int, g: Int, b: Int) {
        prefs.saveColor(r, g, b)
        prefs.savePower(true)
        _ledState.value = SavedLedState(r, g, b, true)
        scope.launch {
            val seq = nextSeq()
            LedDeviceSpec.TARGETS.forEach { spec ->
                writeRaw(spec, spec.colorCommand(r, g, b, seq))
                delay(40)
            }
        }
    }

    fun setAllPower(on: Boolean) {
        val current = _ledState.value
        prefs.savePower(on)
        _ledState.value = current.copy(isOn = on)
        scope.launch {
            val seq = nextSeq()
            LedDeviceSpec.TARGETS.forEach { spec ->
                writeRaw(spec, spec.powerCommand(on, current.r, current.g, current.b, seq))
                delay(40)
            }
        }
    }

    fun setSinglePower(spec: LedDeviceSpec, on: Boolean) {
        val current = _ledState.value
        scope.launch {
            writeRaw(spec, spec.powerCommand(on, current.r, current.g, current.b, nextSeq()))
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeRaw(spec: LedDeviceSpec, payload: ByteArray) {
        val gatt = gattMap[spec.id] ?: return
        val ch = charMap[spec.id] ?: return
        val writeType = if (spec.writeWithoutResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(ch, payload, writeType)
        } else {
            @Suppress("DEPRECATION")
            ch.writeType = writeType
            @Suppress("DEPRECATION")
            ch.value = payload
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(ch)
        }
    }

    private fun nextSeq(): Int = seqCounter.getAndIncrement() and 0xFF

    private fun updateStatus(id: String, state: ConnState) {
        _statuses.update { it + (id to state) }
    }

    @SuppressLint("MissingPermission")
    fun release() {
        stopScan()
        gattMap.values.forEach { it.disconnect(); it.close() }
        gattMap.clear()
        charMap.clear()
        scope.cancel()
    }
}
