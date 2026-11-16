package com.bioos.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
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
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt

class PolarH9Manager(
    private val context: Context,
    private val bus: BioEventBus,
    private val scope: CoroutineScope
) {
    companion object {
        val HR_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HR_MEASUREMENT_UUID: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val CLIENT_CHAR_CONFIG_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val STALE_TIMEOUT_MS = 5_000L
        private const val MIN_RR_FOR_HRV = 10
        private const val MAX_RR_WINDOW = 60
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }

    private var bluetoothGatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null
    private var watchdogJob: Job? = null
    private val recentRrWindow = ArrayDeque<Double>(MAX_RR_WINDOW)
    private var rhythmJumps = 0
    private var latestRhythmNote = "Rytm stabilny"

    private fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    fun startScanAndConnect() {
        if (!hasBlePermissions()) {
            bus.updateHeartRate(
                HeartRateSnapshot(status = SensorStatus.ERROR, statusNote = "Brak uprawnień Bluetooth")
            )
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            bus.updateHeartRate(
                HeartRateSnapshot(status = SensorStatus.ERROR, statusNote = "Bluetooth jest wyłączony")
            )
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: run {
            bus.updateHeartRate(
                HeartRateSnapshot(status = SensorStatus.ERROR, statusNote = "Brak skanera BLE")
            )
            return
        }

        stopScanOnly()
        startWatchdog()
        bus.updateHeartRate(
            HeartRateSnapshot(status = SensorStatus.SCANNING, statusNote = "Szukanie Polar H9...")
        )

        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(HR_SERVICE_UUID)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val deviceName = result.device.name.orEmpty()
                if (deviceName.contains("Polar", ignoreCase = true)) {
                    stopScanOnly()
                    bus.updateHeartRate(
                        HeartRateSnapshot(status = SensorStatus.CONNECTING, statusNote = "Łączenie z $deviceName...")
                    )
                    bluetoothGatt?.close()
                    bluetoothGatt = result.device.connectGatt(context, true, gattCallback)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                bus.updateHeartRate(
                    HeartRateSnapshot(status = SensorStatus.ERROR, statusNote = "Błąd skanowania BLE ($errorCode)")
                )
            }
        }
        scanCallback = callback
        scanner.startScan(listOf(filter), settings, callback)
    }

    @SuppressLint("MissingPermission")
    private fun stopScanOnly() {
        val cb = scanCallback ?: return
        if (hasBlePermissions()) {
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb) }
        }
        scanCallback = null
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    recentRrWindow.clear()
                    rhythmJumps = 0
                    latestRhythmNote = "Rytm stabilny"
                    bus.updateHeartRate(
                        HeartRateSnapshot(
                            status = SensorStatus.CONNECTED_NO_DATA,
                            statusNote = "Połączono — oczekiwanie na pakiet tętna"
                        )
                    )
                    if (hasBlePermissions()) gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    recentRrWindow.clear()
                    val prev = bus.heartRate.value
                    bus.updateHeartRate(
                        prev.copy(
                            status = SensorStatus.DISCONNECTED,
                            statusNote = "Pas Polar rozłączony"
                        )
                    )
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (!hasBlePermissions()) return
            val hrChar = gatt.getService(HR_SERVICE_UUID)?.getCharacteristic(HR_MEASUREMENT_UUID) ?: return
            gatt.setCharacteristicNotification(hrChar, true)
            val descriptor = hrChar.getDescriptor(CLIENT_CHAR_CONFIG_UUID) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
        }

        @Deprecated("Deprecated in Android 13")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == HR_MEASUREMENT_UUID) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: return
                parseHeartRatePacket(bytes)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (characteristic.uuid == HR_MEASUREMENT_UUID) {
                parseHeartRatePacket(value)
            }
        }
    }

    private fun parseHeartRatePacket(data: ByteArray) {
        if (data.isEmpty()) return
        val flags = data[0].toInt()
        val isUint16 = (flags and 0x01) != 0
        val hasEnergyExpended = (flags and 0x08) != 0
        val hasRrIntervals = (flags and 0x10) != 0

        var offset = 1
        if (isUint16 && offset + 1 >= data.size) return
        if (!isUint16 && offset >= data.size) return

        val bpm = if (isUint16) {
            val v = (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
            offset += 2
            v
        } else {
            val v = data[offset].toInt() and 0xFF
            offset += 1
            v
        }

        if (hasEnergyExpended) offset += 2

        if (hasRrIntervals) {
            while (offset + 1 < data.size) {
                val rawRr = (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
                offset += 2
                val rrMs = (rawRr * 1000.0) / 1024.0
                if (rrMs in 300.0..2000.0) {
                    val prevRr = recentRrWindow.lastOrNull()
                    if (prevRr != null) {
                        val relJump = abs(rrMs - prevRr) / prevRr
                        if (relJump > 0.22) {
                            rhythmJumps++
                            latestRhythmNote = "Wykryto skok odstępu R-R (${(relJump * 100).toInt()}%) — możliwe pobudzenie dodatkowe lub ruch pasa"
                        }
                    }
                    if (recentRrWindow.size >= MAX_RR_WINDOW) recentRrWindow.removeFirst()
                    recentRrWindow.addLast(rrMs)
                }
            }
        }

        val rrSnapshot = recentRrWindow.toList()
        val rmssd = if (rrSnapshot.size >= MIN_RR_FOR_HRV) computeRmssd(rrSnapshot) else null
        val now = System.currentTimeMillis()

        bus.updateHeartRate(
            HeartRateSnapshot(
                bpm = if (bpm > 0) bpm else null,
                rmssdMs = rmssd,
                rrCountInWindow = rrSnapshot.size,
                rhythmJumpsCount = rhythmJumps,
                latestRhythmNote = latestRhythmNote,
                lastPacketTimestampMs = now,
                status = if (bpm > 0) SensorStatus.LIVE else SensorStatus.CONNECTED_NO_DATA,
                statusNote = if (bpm > 0) "Sygnał na żywo" else "Brak kontaktu elektrod pasa (0 BPM)"
            )
        )
    }

    private fun computeRmssd(rrMs: List<Double>): Double {
        if (rrMs.size < 2) return 0.0
        var sumSqDiff = 0.0
        for (i in 1 until rrMs.size) {
            val diff = rrMs[i] - rrMs[i - 1]
            sumSqDiff += diff * diff
        }
        return sqrt(sumSqDiff / (rrMs.size - 1))
    }

    private fun startWatchdog() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val snap = bus.heartRate.value
                val now = System.currentTimeMillis()
                if (snap.status == SensorStatus.LIVE && snap.lastPacketTimestampMs > 0L) {
                    val age = now - snap.lastPacketTimestampMs
                    if (age > STALE_TIMEOUT_MS) {
                        bus.updateHeartRate(
                            snap.copy(
                                status = SensorStatus.STALE,
                                statusNote = "Pomiar nieaktualny (${age / 1000}s bez pakietu)"
                            )
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        watchdogJob?.cancel()
        watchdogJob = null
        stopScanOnly()
        if (hasBlePermissions()) {
            runCatching { bluetoothGatt?.close() }
        }
        bluetoothGatt = null
        recentRrWindow.clear()
        bus.updateHeartRate(HeartRateSnapshot(status = SensorStatus.DISCONNECTED, statusNote = "Rozłączono"))
    }
}