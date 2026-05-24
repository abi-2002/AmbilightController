package com.ambilight.controller

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ClassicBluetoothDevice(
    val name: String,
    val address: String,
    val bondState: Int
)

data class BluetoothConnectionState(
    val isScanning: Boolean = false,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val status: String = "Idle"
)

class BluetoothViewModel : ViewModel() {
    private val _discoveredDevices = MutableStateFlow<List<ClassicBluetoothDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<ClassicBluetoothDevice>> = _discoveredDevices.asStateFlow()

    private val _addedDevices = MutableStateFlow<List<ClassicBluetoothDevice>>(emptyList())
    val addedDevices: StateFlow<List<ClassicBluetoothDevice>> = _addedDevices.asStateFlow()

    private val _connectionState = MutableStateFlow(BluetoothConnectionState())
    val connectionState: StateFlow<BluetoothConnectionState> = _connectionState.asStateFlow()

    fun setDiscoveredDevices(devices: List<ClassicBluetoothDevice>) {
        _discoveredDevices.value = devices
    }

    fun clearDiscoveredDevices() {
        _discoveredDevices.value = emptyList()
    }

    fun setAddedDevices(devices: List<ClassicBluetoothDevice>) {
        _addedDevices.value = devices.sortedBy { it.name.lowercase() }
    }

    fun addDevice(device: ClassicBluetoothDevice) {
        if (_addedDevices.value.any { it.address == device.address }) {
            return
        }
        _addedDevices.value = (_addedDevices.value + device).sortedBy { it.name.lowercase() }
    }

    fun removeDevice(address: String) {
        _addedDevices.value = _addedDevices.value.filter { it.address != address }
    }

    fun setConnectionState(state: BluetoothConnectionState) {
        _connectionState.value = state
    }
}