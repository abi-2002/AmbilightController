package com.ambilight.controller

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

data class RgbColor(
    val red: Int,
    val green: Int,
    val blue: Int
)

class ClassicBluetoothClient(
    private val activity: Activity
) {
    companion object {
        const val FRAME_START = 255
        const val COLOR_COMMAND = 1

        private const val TAG = "ClassicBluetoothClient"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private val manager =
        activity.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? = manager.adapter
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _devices = MutableStateFlow<List<ClassicBluetoothDevice>>(emptyList())
    val devices: StateFlow<List<ClassicBluetoothDevice>> = _devices.asStateFlow()

    private val _connectionState = MutableStateFlow(BluetoothConnectionState())
    val connectionState: StateFlow<BluetoothConnectionState> = _connectionState.asStateFlow()

    private var bluetoothSocket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null
    private var connectJob: Job? = null
    private var receiverRegistered = false

    init {
        registerReceiver()
    }

    fun isBluetoothEnabled(): Boolean {
        return adapter?.isEnabled == true
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    fun startDiscovery() {
        if (_connectionState.value.isScanning) {
            return
        }

        if (adapter == null) {
            updateState(_connectionState.value.copy(status = "Bluetooth adapter unavailable"))
            return
        }

        if (!adapter.isEnabled) {
            updateState(_connectionState.value.copy(status = "Bluetooth is turned off"))
            return
        }

        seedBondedDevices()

        if (adapter.isDiscovering) {
            adapter.cancelDiscovery()
        }

        val started = adapter.startDiscovery()
        updateState(
            _connectionState.value.copy(
                isScanning = started,
                status = if (started) "Searching for classic Bluetooth devices" else "Discovery could not start"
            )
        )
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    fun stopDiscovery() {
        if (adapter?.isDiscovering == true) {
            adapter.cancelDiscovery()
        }

        updateState(
            _connectionState.value.copy(
                isScanning = false,
                status = if (_connectionState.value.isConnected) "Connected" else "Discovery stopped"
            )
        )
    }

    @RequiresPermission(
        allOf = [
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        ]
    )
    fun connect(address: String) {
        val bluetoothAdapter = adapter
        if (bluetoothAdapter == null) {
            updateState(BluetoothConnectionState(status = "Bluetooth adapter unavailable"))
            return
        }

        stopDiscovery()
        connectJob?.cancel()
        closeSocket()

        val device = runCatching { bluetoothAdapter.getRemoteDevice(address) }.getOrNull()
        if (device == null) {
            updateState(BluetoothConnectionState(status = "Unable to resolve device"))
            return
        }

        val knownDevice = _devices.value.firstOrNull { it.address == address }
        updateState(
            BluetoothConnectionState(
                isConnecting = true,
                deviceName = knownDevice?.name,
                deviceAddress = address,
                status = "Connecting to ${knownDevice?.name ?: address}"
            )
        )

        connectJob = scope.launch {
            try {
                val socket = connectSocket(device)
                bluetoothSocket = socket
                outputStream = socket.outputStream
                updateState(
                    BluetoothConnectionState(
                        isConnected = true,
                        deviceName = resolveDisplayName(device),
                        deviceAddress = device.address,
                        status = "Connected"
                    )
                )
            } catch (cancelled: CancellationException) {
                closeSocket()
                throw cancelled
            } catch (e: IOException) {
                Log.e(TAG, "Classic Bluetooth connect failed", e)
                closeSocket()
                updateState(
                    BluetoothConnectionState(
                        status = "Connection failed: ${e.message ?: "I/O error"}"
                    )
                )
            }
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        closeSocket()

        updateState(
            _connectionState.value.copy(
                isConnecting = false,
                isConnected = false,
                deviceName = null,
                deviceAddress = null,
                status = "Disconnected"
            )
        )
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun sendColorFrame(brightness: Int, color: RgbColor): Boolean {
        val stream = outputStream ?: return false
        val clampedBrightness = brightness.coerceIn(0, 255)
        val payload = byteArrayOf(
            FRAME_START.toByte(),
            clampedBrightness.toByte(),
            COLOR_COMMAND.toByte(),
            color.red.coerceIn(0, 255).toByte(),
            color.green.coerceIn(0, 255).toByte(),
            color.blue.coerceIn(0, 255).toByte()
        )

        scope.launch {
            try {
                stream.write(payload)
                stream.flush()
                updateState(
                    _connectionState.value.copy(
                        status = "Color updated"
                    )
                )
            } catch (e: IOException) {
                Log.e(TAG, "Sending frame failed", e)
                closeSocket()
                updateState(
                    _connectionState.value.copy(
                        isConnecting = false,
                        isConnected = false,
                        deviceName = null,
                        deviceAddress = null,
                        status = "Send failed: ${e.message ?: "I/O error"}"
                    )
                )
            }
        }

        return true
    }

    fun close() {
        connectJob?.cancel()
        closeSocket()
        unregisterReceiver()
        scope.cancel()
    }

    @SuppressLint("MissingPermission")
    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    private fun seedBondedDevices() {
        val bonded = adapter?.bondedDevices.orEmpty()
            .map { device ->
                ClassicBluetoothDevice(
                    name = resolveDeviceName(device),
                    address = device.address,
                    bondState = device.bondState
                )
            }
            .sortedBy { it.name.lowercase() }

        _devices.value = mergeDevices(_devices.value, bonded)
    }

    @SuppressLint("MissingPermission")
    private fun registerReceiver() {
        if (receiverRegistered) {
            return
        }

        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_FOUND)
        }

        ContextCompat.registerReceiver(
            activity,
            discoveryReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    private fun unregisterReceiver() {
        if (!receiverRegistered) {
            return
        }

        runCatching { activity.unregisterReceiver(discoveryReceiver) }
        receiverRegistered = false
    }

    @SuppressLint("MissingPermission")
    private fun connectSocket(device: BluetoothDevice): BluetoothSocket {
        val secureSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
        return try {
            adapter?.cancelDiscovery()
            secureSocket.connect()
            secureSocket
        } catch (secureFailure: IOException) {
            Log.w(TAG, "Secure RFCOMM connect failed, trying insecure socket", secureFailure)
            runCatching { secureSocket.close() }

            val insecureSocket = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
            adapter?.cancelDiscovery()
            insecureSocket.connect()
            insecureSocket
        }
    }

    private fun closeSocket() {
        runCatching { outputStream?.close() }
        runCatching { bluetoothSocket?.close() }
        outputStream = null
        bluetoothSocket = null
    }

    private fun updateState(state: BluetoothConnectionState) {
        _connectionState.value = state
    }

    private fun mergeDevices(
        current: List<ClassicBluetoothDevice>,
        incoming: List<ClassicBluetoothDevice>
    ): List<ClassicBluetoothDevice> {
        val merged = LinkedHashMap<String, ClassicBluetoothDevice>()
        current.forEach { merged[it.address] = it }
        incoming.forEach { merged[it.address] = it }
        return merged.values.sortedWith(
            compareByDescending<ClassicBluetoothDevice> { it.bondState == BluetoothDevice.BOND_BONDED }
                .thenBy { it.name.lowercase() }
        )
    }

    @SuppressLint("MissingPermission")
    private fun resolveDisplayName(device: BluetoothDevice): String {
        return device.name ?: "Unknown device"
    }

    @SuppressLint("MissingPermission")
    private fun resolveDeviceName(device: BluetoothDevice): String {
        return device.name ?: "Unknown device"
    }

    private val discoveryReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    updateState(
                        _connectionState.value.copy(
                            isScanning = true,
                            status = "Searching for classic Bluetooth devices"
                        )
                    )
                }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    updateState(
                        _connectionState.value.copy(
                            isScanning = false,
                            status = if (_connectionState.value.isConnected) {
                                "Connected"
                            } else if (_devices.value.isEmpty()) {
                                "No classic Bluetooth devices found"
                            } else {
                                "Discovery finished"
                            }
                        )
                    )
                }

                BluetoothDevice.ACTION_FOUND -> {
                    val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    } ?: return

                    val discovered = ClassicBluetoothDevice(
                        name = resolveDeviceName(device),
                        address = device.address,
                        bondState = device.bondState
                    )
                    _devices.value = mergeDevices(_devices.value, listOf(discovered))
                }
            }
        }
    }
}