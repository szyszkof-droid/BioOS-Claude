package com.bioos.sensors

import android.Manifest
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
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.bioos.core.bus.SensorStatus
import com.bioos.core.log.BioLog
import com.bioos.domain.hrv.HrPacket
import com.bioos.domain.hrv.HrPacketParser
import com.bioos.domain.hrv.ReconnectPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Polar H9 przez standardowy BLE Heart Rate Service (0x180D / 0x2A37) — bez Polar SDK.
 * Utrzymuje połączenie: po rozłączeniu łączy się ponownie z rosnącym opóźnieniem ([ReconnectPolicy]), po zgubieniu pakietów
 * wymusza nowe połączenie, po włączeniu Bluetooth wznawia. Emituje surowe pakiety — liczeniem HRV zajmuje się [com.bioos.data.hr.HeartRateHub].
 *
 * H9 ma jedno połączenie BLE i NIE ma pamięci: bez telefonu przy sobie dane z treningu przepadają.
 */
class PolarH9Manager(
    context: Context,
    private val scope: CoroutineScope,
    private val policy: ReconnectPolicy = ReconnectPolicy(),
    private val clock: () -> Long = System::currentTimeMillis
) : HeartRateSource {

    companion object {
        val HR_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HR_MEASUREMENT_UUID: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val CLIENT_CHAR_CONFIG_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val PREFS = "polar_h9"
        private const val K_ADDRESS = "address"
        private const val NO_PACKET_RECONNECT_MS = 15_000L
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val RESCAN_AFTER_ATTEMPTS = 4
        const val NOT_FOUND_MESSAGE = "Nie znaleziono pasa H9 — sprawdź, czy jest założony i zwilżony."
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _packets = MutableSharedFlow<HrPacket>(extraBufferCapacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val packets: SharedFlow<HrPacket> = _packets.asSharedFlow()
    private val _link = MutableStateFlow(HrLink(SensorStatus.DISCONNECTED, "Rozłączony"))
    override val link: StateFlow<HrLink> = _link.asStateFlow()

    private val lock = Any()
    @Volatile private var wanted = false
    private var everConnected = false
    private var attempts = 0
    private var gatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null
    private var reconnectJob: Job? = null
    private var watchdogJob: Job? = null
    private var receiverRegistered = false
    @Volatile private var lastPacketAt = 0L
    @Volatile private var connectedAt = 0L
    @Volatile private var connectingSince = 0L
    private var malformed = 0

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_OFF -> synchronized(lock) {
                    if (!wanted) return
                    cancelJobs(keepWatchdog = true); closeGatt()
                    setLink(SensorStatus.ERROR, "Bluetooth wyłączony — po włączeniu połączenie zostanie wznowione automatycznie")
                }
                BluetoothAdapter.STATE_ON -> synchronized(lock) {
                    if (!wanted) return
                    attempts = 0
                    connectOrScan()
                }
            }
        }
    }

    private fun setLink(status: SensorStatus, note: String) { _link.value = HrLink(status, note) }

    private fun hasBlePermissions(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }

    // ---------- HeartRateSource ----------

    override fun start() {
        synchronized(lock) {
            // idempotentne: drugi start przy trwającym łączeniu/połączeniu niczego nie zrywa
            val st = _link.value.status
            if (wanted && st != SensorStatus.DISCONNECTED && st != SensorStatus.ERROR) return
            wanted = true
            everConnected = false
            attempts = 0
            BioLog.i("Polar H9: start łączenia")
            if (!receiverRegistered) {
                runCatching {
                    ContextCompat.registerReceiver(appContext, btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
                    receiverRegistered = true
                }.onFailure { BioLog.e("Nie udało się zarejestrować odbiornika stanu Bluetooth", it) }
            }
            startWatchdog()
            connectOrScan()
        }
    }

    @SuppressLint("MissingPermission")
    override fun stop() {
        synchronized(lock) {
            wanted = false
            cancelJobs(keepWatchdog = false)
            stopScanOnly()
            closeGatt()
            if (receiverRegistered) {
                runCatching { appContext.unregisterReceiver(btReceiver) }
                receiverRegistered = false
            }
            everConnected = false
            lastPacketAt = 0L; connectedAt = 0L; connectingSince = 0L
            BioLog.i("Polar H9: rozłączono na żądanie")
            setLink(SensorStatus.DISCONNECTED, "Rozłączono")
        }
    }

    // ---------- łączenie ----------

    /** Wywoływać pod [lock]. */
    @SuppressLint("MissingPermission")
    private fun connectOrScan() {
        if (!hasBlePermissions()) {
            setLink(SensorStatus.ERROR, "Brak uprawnień Bluetooth (BLUETOOTH_SCAN / BLUETOOTH_CONNECT) — zezwól i połącz ponownie")
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null) { setLink(SensorStatus.ERROR, "Brak Bluetooth w tym urządzeniu"); return }
        if (!adapter.isEnabled) { setLink(SensorStatus.ERROR, "Bluetooth jest wyłączony — po włączeniu połączenie zostanie wznowione automatycznie"); return }
        val saved = prefs.getString(K_ADDRESS, null)
        if (saved != null) {
            val device = runCatching { adapter.getRemoteDevice(saved) }.getOrNull()
            if (device != null) { connectTo(device, device.safeName()); return }
            prefs.edit().remove(K_ADDRESS).apply()
        }
        scan(adapter)
    }

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.safeName(): String = runCatching { name }.getOrNull().orEmpty().ifBlank { "Polar H9" }

    @SuppressLint("MissingPermission")
    private fun scan(adapter: BluetoothAdapter) {
        stopScanOnly()
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) { setLink(SensorStatus.ERROR, "Brak skanera BLE"); return }
        connectingSince = clock()
        setLink(SensorStatus.SCANNING, "Szukanie Polar H9…")
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(HR_SERVICE_UUID)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = runCatching { result.device.name }.getOrNull().orEmpty()
                if (name.contains("Polar", ignoreCase = true)) {
                    synchronized(lock) {
                        if (!wanted) return
                        stopScanOnly()
                        prefs.edit().putString(K_ADDRESS, result.device.address).apply()
                        connectTo(result.device, name)
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                synchronized(lock) {
                    if (wanted) scheduleReconnect("błąd skanowania BLE ($errorCode)")
                    else setLink(SensorStatus.ERROR, "Błąd skanowania BLE ($errorCode)")
                }
            }
        }
        scanCallback = cb
        try {
            scanner.startScan(listOf(filter), settings, cb)
        } catch (e: Exception) {
            BioLog.e("Start skanowania BLE nie powiódł się", e)
            scanCallback = null
            scheduleReconnect("nie udało się uruchomić skanowania: ${e.message ?: e::class.java.simpleName}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanOnly() {
        val cb = scanCallback ?: return
        scanCallback = null
        if (hasBlePermissions()) runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb) }
    }

    @SuppressLint("MissingPermission")
    private fun connectTo(device: BluetoothDevice, name: String) {
        closeGatt()
        connectingSince = clock()
        connectedAt = 0L
        lastPacketAt = 0L
        setLink(SensorStatus.CONNECTING, "Łączenie z $name…")
        try {
            gatt = device.connectGatt(appContext, true, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            BioLog.e("connectGatt nie powiodło się", e)
            scheduleReconnect("nie udało się połączyć: ${e.message ?: e::class.java.simpleName}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        val g = gatt ?: return
        gatt = null
        if (hasBlePermissions()) runCatching { g.disconnect(); g.close() }
    }

    private fun cancelJobs(keepWatchdog: Boolean) {
        reconnectJob?.cancel(); reconnectJob = null
        if (!keepWatchdog) { watchdogJob?.cancel(); watchdogJob = null }
    }

    /** Planuje kolejną próbę z opóźnieniem z polityki; po kilku nieudanych próbach zapomina adres i szuka paska od nowa. Pod [lock]. */
    private fun scheduleReconnect(reason: String) {
        if (!wanted) return
        reconnectJob?.cancel()
        attempts++
        connectedAt = 0L; lastPacketAt = 0L
        if (!everConnected && policy.isInitialScanExhausted(attempts)) {
            wanted = false
            cancelJobs(keepWatchdog = false)
            stopScanOnly()
            closeGatt()
            prefs.edit().remove(K_ADDRESS).apply()
            BioLog.i("Polar H9: przerwano szukanie po $attempts próbach ($reason)")
            setLink(SensorStatus.ERROR, NOT_FOUND_MESSAGE)
            return
        }
        val wait = policy.delayMs(attempts)
        BioLog.i("Polar H9: ponowne łączenie (próba $attempts za ${wait / 1000} s): $reason")
        setLink(SensorStatus.CONNECTING, "Ponowne łączenie (próba $attempts) za ${wait / 1000} s — $reason")
        reconnectJob = scope.launch {
            delay(wait)
            synchronized(lock) {
                if (!wanted) return@launch
                if (attempts >= RESCAN_AFTER_ATTEMPTS) prefs.edit().remove(K_ADDRESS).apply()
                closeGatt(); stopScanOnly()
                connectOrScan()
            }
        }
    }

    /** Nadzór: brak pakietów po połączeniu albo zbyt długie łączenie → wymuszone ponowne połączenie. */
    private fun startWatchdog() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = scope.launch {
            while (isActive) {
                delay(2_000L)
                synchronized(lock) {
                    if (!wanted) return@synchronized
                    val now = clock()
                    val status = _link.value.status
                    when {
                        status == SensorStatus.CONNECTED_NO_DATA && connectedAt > 0 && lastPacketAt == 0L && now - connectedAt > NO_PACKET_RECONNECT_MS ->
                            scheduleReconnect("połączono, ale pas nie wysyła tętna od ${NO_PACKET_RECONNECT_MS / 1000} s")
                        lastPacketAt > 0 && now - lastPacketAt > NO_PACKET_RECONNECT_MS && (status == SensorStatus.CONNECTED_NO_DATA || status == SensorStatus.LIVE) ->
                            scheduleReconnect("brak pakietów od ${(now - lastPacketAt) / 1000} s")
                        (status == SensorStatus.CONNECTING || status == SensorStatus.SCANNING) && reconnectJob?.isActive != true &&
                            connectingSince > 0 && now - connectingSince > CONNECT_TIMEOUT_MS ->
                            scheduleReconnect("nie udało się połączyć w ${CONNECT_TIMEOUT_MS / 1000} s")
                        else -> {}
                    }
                }
            }
        }
    }

    // ---------- GATT ----------

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            synchronized(lock) {
                if (g !== gatt) { runCatching { g.close() }; return }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        everConnected = true
                        connectedAt = clock(); lastPacketAt = 0L
                        BioLog.i("Polar H9: połączono GATT, odkrywanie usług")
                        setLink(SensorStatus.CONNECTED_NO_DATA, "Połączono — oczekiwanie na pakiet tętna")
                        if (hasBlePermissions()) g.discoverServices()
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        closeGatt()
                        if (wanted) scheduleReconnect("rozłączono (kod $status) — pas poza zasięgiem lub wyłączony")
                        else setLink(SensorStatus.DISCONNECTED, "Pas Polar rozłączony")
                    }
                    else -> {}
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            synchronized(lock) {
                if (g !== gatt || !hasBlePermissions()) return
                val hrChar = g.getService(HR_SERVICE_UUID)?.getCharacteristic(HR_MEASUREMENT_UUID)
                if (status != BluetoothGatt.GATT_SUCCESS || hrChar == null) {
                    scheduleReconnect("nie znaleziono usługi tętna (kod $status)")
                    return
                }
                g.setCharacteristicNotification(hrChar, true)
                val descriptor = hrChar.getDescriptor(CLIENT_CHAR_CONFIG_UUID)
                if (descriptor == null) { scheduleReconnect("brak deskryptora powiadomień tętna"); return }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(descriptor)
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) synchronized(lock) {
                if (g === gatt) scheduleReconnect("nie udało się włączyć powiadomień tętna (kod $status)")
            }
        }

        @Deprecated("Deprecated in Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == HR_MEASUREMENT_UUID) {
                @Suppress("DEPRECATION")
                handle(characteristic.value)
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == HR_MEASUREMENT_UUID) handle(value)
        }
    }

    private fun handle(bytes: ByteArray?) {
        val now = clock()
        val p = if (bytes == null) null else HrPacketParser.parse(bytes, now)
        if (p == null) {
            // uszkodzony pakiet: nie wolno go ciszej pominąć — liczymy i logujemy (pierwszy i co 50.)
            malformed++
            if (malformed == 1 || malformed % 50 == 0) BioLog.e("Uszkodzony pakiet tętna z H9 (łącznie: $malformed)")
            return
        }
        lastPacketAt = now
        attempts = 0
        _packets.tryEmit(p)
    }
}
