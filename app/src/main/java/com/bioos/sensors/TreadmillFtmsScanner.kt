package com.bioos.sensors

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import com.bioos.domain.cardio.FtmsTreadmillParser
import com.bioos.domain.cardio.FtmsTreadmillSample
import com.bioos.ui.permissions.Perms
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class FtmsUiState(
    val active: Boolean = false,
    val connected: Boolean = false,
    val deviceName: String? = null,
    val statusText: String = "Niepołączono z bieżnią FTMS",
    val latest: FtmsTreadmillSample? = null
)

/**
 * Odbiornik Bluetooth Low Energy dla bieżni zgodnych z Fitness Machine Service (FTMS 0x1826 / Treadmill Data 0x2ACD).
 * Pozwala na spike na bieżni na siłowni oraz odczyt prędkości, nachylenia, przewyższenia i dystansu na żywo obok tętna z Polar H9.
 */
class TreadmillFtmsScanner(context: Context) {
    private val appContext = context.applicationContext
    private val ftmsServiceUuid = UUID.fromString(FtmsTreadmillParser.FTMS_SERVICE_UUID)
    private val treadmillCharUuid = UUID.fromString(FtmsTreadmillParser.TREADMILL_DATA_CHAR_UUID)
    private val cccdUuid = UUID.fromString(FtmsTreadmillParser.CLIENT_CONFIG_DESCRIPTOR_UUID)

    private val _state = MutableStateFlow(FtmsUiState())
    val state: StateFlow<FtmsUiState> = _state.asStateFlow()

    private var scanCallback: ScanCallback? = null
    private var gatt: BluetoothGatt? = null

    private val bluetoothAdapter: BluetoothAdapter?
        get() = (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    @SuppressLint("MissingPermission")
    fun startScan(): Boolean {
        if (!Perms.granted(appContext, Perms.ble())) {
            _state.value = FtmsUiState(active = false, statusText = "Brak zgody Bluetooth na skanowanie bieżni FTMS.")
            return false
        }
        val adapter = bluetoothAdapter
        val scanner = adapter?.bluetoothLeScanner
        if (adapter == null || !adapter.isEnabled || scanner == null) {
            _state.value = FtmsUiState(active = false, statusText = "Włącz Bluetooth, aby wyszukać bieżnię FTMS.")
            return false
        }
        stop()
        _state.value = FtmsUiState(active = true, statusText = "Szukam bieżni Bluetooth FTMS (0x1826)…")
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(ftmsServiceUuid)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Bieżnia FTMS (${device.address})"
                stopScanOnly()
                connectTo(device, name)
            }

            override fun onScanFailed(errorCode: Int) {
                stopScanOnly()
                _state.value = FtmsUiState(active = false, statusText = "Błąd skanowania BLE ($errorCode).")
            }
        }
        scanCallback = cb
        return try {
            scanner.startScan(listOf(filter), settings, cb)
            true
        } catch (e: Exception) {
            scanCallback = null
            _state.value = FtmsUiState(active = false, statusText = "Nie udało się uruchomić skanowania FTMS: ${e.message ?: "błąd BLE"}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanOnly() {
        val cb = scanCallback ?: return
        scanCallback = null
        if (Perms.granted(appContext, Perms.ble())) {
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectTo(device: BluetoothDevice, name: String) {
        _state.value = FtmsUiState(active = true, deviceName = name, statusText = "Łączenie z $name…")
        gatt = runCatching {
            device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull()
        if (gatt == null) {
            _state.value = FtmsUiState(active = false, statusText = "Nie udało się połączyć z $name.")
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        stopScanOnly()
        val g = gatt
        gatt = null
        if (g != null && Perms.granted(appContext, Perms.ble())) {
            runCatching { g.disconnect(); g.close() }
        }
        _state.value = FtmsUiState(active = false, statusText = "Niepołączono z bieżnią FTMS")
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) { runCatching { g.close() }; return }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    _state.value = _state.value.copy(active = true, connected = true, statusText = "Połączono z ${_state.value.deviceName ?: "bieżnią"} — odczyt FTMS…")
                    if (Perms.granted(appContext, Perms.ble())) g.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    stop()
                    _state.value = FtmsUiState(active = false, statusText = "Rozłączono z bieżnią FTMS (kod $status).")
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt || !Perms.granted(appContext, Perms.ble())) return
            val ch = g.getService(ftmsServiceUuid)?.getCharacteristic(treadmillCharUuid)
            if (status != BluetoothGatt.GATT_SUCCESS || ch == null) {
                _state.value = _state.value.copy(statusText = "Maszyna ma FTMS, ale brak charakterystyki Treadmill Data (0x2ACD).")
                return
            }
            g.setCharacteristicNotification(ch, true)
            val descriptor = ch.getDescriptor(cccdUuid) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(descriptor)
            }
            _state.value = _state.value.copy(statusText = "Odbiór danych FTMS z ${_state.value.deviceName ?: "bieżni"} ✓")
        }

        @Deprecated("Deprecated in Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == treadmillCharUuid) {
                @Suppress("DEPRECATION")
                handleBytes(characteristic.value)
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == treadmillCharUuid) handleBytes(value)
        }
    }

    private fun handleBytes(bytes: ByteArray?) {
        val sample = bytes?.let { FtmsTreadmillParser.parse(it) } ?: return
        _state.value = _state.value.copy(
            active = true,
            connected = true,
            latest = sample,
            statusText = "FTMS na żywo (${_state.value.deviceName ?: "bieżnia"})"
        )
    }
}
