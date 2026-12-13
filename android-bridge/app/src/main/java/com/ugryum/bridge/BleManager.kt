package com.ugryum.bridge

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

@SuppressLint("MissingPermission")
object BleManager {
    val SVC_UUID: UUID = UUID.fromString("50495044-4247-4B45-5950-455400000001")
    val RX_UUID: UUID = UUID.fromString("50495044-4247-4B45-5950-455400000002")
    private var gatt: BluetoothGatt? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private var scanning = false
    private val queue = ConcurrentLinkedQueue<String>()
    private var busy = false
    private val mainHandler = Handler(Looper.getMainLooper())
    var statusText = "Disconnected"
    var onStatus: ((String) -> Unit)? = null

    private fun updateStatus(s: String) {
        statusText = s
        mainHandler.post { onStatus?.invoke(s) }
    }

    fun connect(context: Context) {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
        val adapter = mgr.adapter ?: return
        if (!adapter.isEnabled) { updateStatus("Enable Bluetooth"); return }
        if (gatt != null && rxChar != null) { syncTime(); return }
        if (scanning) return
        val scanner = adapter.bluetoothLeScanner ?: return
        scanning = true
        updateStatus("Scanning for Ugryum...")
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.device.name ?: result.scanRecord?.deviceName ?: ""
                if (name.contains("Ugryum", true) || name.contains("Pip", true)) {
                    scanning = false
                    scanner.stopScan(this)
                    updateStatus("Connecting to $name...")
                    gatt = result.device.connectGatt(context.applicationContext, true, gattCallback, BluetoothDevice.TRANSPORT_LE)
                }
            }
        }
        scanner.startScan(cb)
        mainHandler.postDelayed({
            if (scanning) { scanning = false; scanner.stopScan(cb); updateStatus("Device not found") }
        }, 12000)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                updateStatus("Discovering services...")
                g.requestMtu(247)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                rxChar = null
                busy = false
                queue.clear()
                updateStatus("Disconnected (waiting...)")
            }
        }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            g.discoverServices()
        }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(SVC_UUID)
            rxChar = svc?.getCharacteristic(RX_UUID)
            if (rxChar != null) {
                updateStatus("Connected to Ugryum!")
                syncTime()
            } else updateStatus("Service not found")
        }
        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            busy = false
            drain()
        }
    }

    fun sendLine(raw: String) {
        if (rxChar == null || gatt == null) return
        val clean = raw.replace("\n", " ").replace("\r", " ").trim() + "\n"
        queue.add(clean)
        drain()
    }

    private fun drain() {
        if (busy) return
        val line = queue.poll() ?: return
        val ch = rxChar ?: return
        val g = gatt ?: return
        busy = true
        val bytes = line.toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        } else {
            @Suppress("DEPRECATION")
            ch.value = bytes
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
        mainHandler.postDelayed({
            if (busy) { busy = false; drain() }
        }, 250)
    }

    fun syncTime() {
        val sec = System.currentTimeMillis() / 1000L
        val tzMin = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000
        sendLine("time $sec $tzMin")
    }
}
