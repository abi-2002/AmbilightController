package com.ambilight.controller

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.ambilight.controller.ui.screens.DeviceControlScreen
import com.ambilight.controller.ui.screens.DiscoveryScreen
import com.ambilight.controller.ui.screens.HomeScreen
import com.ambilight.controller.ui.theme.BLEClientTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private sealed interface AppScreen {
    data object Home : AppScreen
    data object Discovery : AppScreen
    data class DeviceControl(val device: ClassicBluetoothDevice) : AppScreen
}

class MainActivity : ComponentActivity() {
    companion object {
        private const val TAG = "MainActivity"
        private const val PREFS_NAME = "ambilight_controller_prefs"
        private const val ADDED_DEVICES_KEY = "added_devices"
        private const val SAVED_COLORS_KEY = "saved_colors"
        private const val DEVICE_PARTS_DELIMITER = "\u001F"
        private const val ITEMS_DELIMITER = "\u001E"
        private const val MAX_SAVED_COLORS = 6
    }

    private lateinit var bluetoothClient: ClassicBluetoothClient
    private lateinit var prefs: SharedPreferences

    private val bluetoothViewModel: BluetoothViewModel by viewModels()

    private var pendingScreenAfterPermission by mutableStateOf<AppScreen?>(null)
    private var pendingConnectDevice by mutableStateOf<ClassicBluetoothDevice?>(null)
    private var savedColors by mutableStateOf<List<RgbColor>>(emptyList())

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (!allGranted) {
            Toast.makeText(
                this,
                "Bluetooth permissions are required to discover and connect",
                Toast.LENGTH_SHORT
            ).show()
            return@registerForActivityResult
        }

        when (val screen = pendingScreenAfterPermission) {
            AppScreen.Discovery -> discoverDevicesIfPermitted()
            is AppScreen.DeviceControl -> connectToDeviceIfPermitted(screen.device)
            else -> if (pendingConnectDevice != null) {
                connectToDeviceIfPermitted(requireNotNull(pendingConnectDevice))
            }
        }
        pendingScreenAfterPermission = null
        pendingConnectDevice = null
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (!bluetoothClient.isBluetoothEnabled()) {
            Toast.makeText(this, "Bluetooth must be enabled", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }

        when (val screen = pendingScreenAfterPermission) {
            AppScreen.Discovery -> discoverDevicesIfPermitted()
            is AppScreen.DeviceControl -> connectToDeviceIfPermitted(screen.device)
            else -> if (pendingConnectDevice != null) {
                connectToDeviceIfPermitted(requireNotNull(pendingConnectDevice))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        bluetoothClient = ClassicBluetoothClient(this)

        lifecycleScope.launch {
            bluetoothClient.devices.collect { bluetoothViewModel.setDiscoveredDevices(it) }
        }
        lifecycleScope.launch {
            bluetoothClient.connectionState.collect { bluetoothViewModel.setConnectionState(it) }
        }

        bluetoothViewModel.setAddedDevices(loadAddedDevices())
        savedColors = loadSavedColors()
        requestPermissionsIfNeeded(passive = true)

        setContent {
            BLEClientTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppContent()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { bluetoothClient.close() }
    }

    @Composable
    private fun AppContent() {
        var currentScreen by remember { mutableStateOf<AppScreen>(AppScreen.Home) }

        BackHandler(enabled = currentScreen != AppScreen.Home) {
            when (currentScreen) {
                AppScreen.Discovery -> {
                    stopDiscoveryIfPermitted()
                    currentScreen = AppScreen.Home
                }

                is AppScreen.DeviceControl -> {
                    disconnectIfPermitted()
                    currentScreen = AppScreen.Home
                }

                AppScreen.Home -> Unit
            }
        }

        when (val screen = currentScreen) {
            AppScreen.Home -> HomeScreen(
                addedDevices = bluetoothViewModel.addedDevices,
                onNewDeviceClick = {
                    currentScreen = AppScreen.Discovery
                    discoverDevicesIfPermitted()
                },
                onDeviceClick = { device ->
                    currentScreen = AppScreen.DeviceControl(device)
                },
                onRemoveDevice = { address -> removeDevice(address) }
            )

            AppScreen.Discovery -> DiscoveryScreen(
                discoveredDevices = bluetoothViewModel.discoveredDevices,
                addedDevices = bluetoothViewModel.addedDevices,
                connectionState = bluetoothViewModel.connectionState,
                onBack = {
                    stopDiscoveryIfPermitted()
                    currentScreen = AppScreen.Home
                },
                onRefresh = { discoverDevicesIfPermitted() },
                onStopDiscovery = { stopDiscoveryIfPermitted() },
                onAddDevice = { device -> addDevice(device) },
                bondStateLabel = { bondStateLabel(it) }
            )

            is AppScreen.DeviceControl -> DeviceControlScreen(
                device = screen.device,
                connectionState = bluetoothViewModel.connectionState,
                savedColors = savedColors,
                onBack = {
                    disconnectIfPermitted()
                    currentScreen = AppScreen.Home
                },
                onConnect = { connectToDeviceIfPermitted(it) },
                onSendFrame = { brightness, color -> sendFrameIfPermitted(brightness, color) },
                onSaveColor = { color -> saveGlobalColor(color) }
            )
        }
    }

    private fun requestPermissionsIfNeeded(passive: Boolean = false) {
        val missing = requiredRuntimePermissions().filterNot(::hasPermission)
        if (missing.isNotEmpty() && !passive) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requiredRuntimePermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasScanPermission(): Boolean {
        return requiredRuntimePermissions().all(::hasPermission)
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true
        }
    }

    private fun discoverDevicesIfPermitted() {
        if (!hasScanPermission()) {
            pendingScreenAfterPermission = AppScreen.Discovery
            requestPermissionsIfNeeded()
            return
        }

        if (!bluetoothClient.isBluetoothEnabled()) {
            pendingScreenAfterPermission = AppScreen.Discovery
            ensureBluetoothEnabled()
            return
        }

        try {
            bluetoothViewModel.clearDiscoveredDevices()
            bluetoothClient.startDiscovery()
        } catch (e: SecurityException) {
            Log.e(TAG, "Classic discovery failed due to missing permission", e)
        }
    }

    private fun stopDiscoveryIfPermitted() {
        if (!hasScanPermission()) {
            return
        }

        try {
            bluetoothClient.stopDiscovery()
        } catch (e: SecurityException) {
            Log.e(TAG, "Stopping classic discovery failed due to missing permission", e)
        }
    }

    private fun connectToDeviceIfPermitted(device: ClassicBluetoothDevice) {
        if (!hasScanPermission() || !hasConnectPermission()) {
            pendingScreenAfterPermission = AppScreen.DeviceControl(device)
            pendingConnectDevice = device
            requestPermissionsIfNeeded()
            return
        }

        if (!bluetoothClient.isBluetoothEnabled()) {
            pendingScreenAfterPermission = AppScreen.DeviceControl(device)
            pendingConnectDevice = device
            ensureBluetoothEnabled()
            return
        }

        try {
            bluetoothClient.connect(device.address)
        } catch (e: SecurityException) {
            Log.e(TAG, "Classic Bluetooth connect failed due to missing permission", e)
        }
    }

    private fun disconnectIfPermitted() {
        if (!hasConnectPermission()) {
            return
        }

        try {
            bluetoothClient.disconnect()
        } catch (e: SecurityException) {
            Log.e(TAG, "Classic Bluetooth disconnect failed due to missing permission", e)
        }
    }

    private fun sendFrameIfPermitted(brightness: Int, color: RgbColor) {
        if (!hasConnectPermission()) {
            return
        }

        try {
            if (!bluetoothClient.sendColorFrame(brightness, color)) {
                Toast.makeText(this, "Connect to a device first", Toast.LENGTH_SHORT).show()
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Classic Bluetooth write failed due to missing permission", e)
        }
    }

    private fun ensureBluetoothEnabled() {
        if (bluetoothClient.isBluetoothEnabled()) {
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasConnectPermission()) {
            return
        }

        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
        enableBluetoothLauncher.launch(intent)
    }

    private fun addDevice(device: ClassicBluetoothDevice) {
        bluetoothViewModel.addDevice(device)
        saveAddedDevices(bluetoothViewModel.addedDevices.value)
    }

    private fun removeDevice(address: String) {
        bluetoothViewModel.removeDevice(address)
        saveAddedDevices(bluetoothViewModel.addedDevices.value)
    }

    private fun saveGlobalColor(color: RgbColor) {
        val next = buildList {
            addAll(savedColors.filterNot { it == color })
            add(color)
        }.takeLast(MAX_SAVED_COLORS)
        savedColors = next
        saveSavedColors(next)
    }

    private fun saveAddedDevices(devices: List<ClassicBluetoothDevice>) {
        val encoded = devices.map { device ->
            listOf(device.name, device.address, device.bondState.toString()).joinToString(DEVICE_PARTS_DELIMITER)
        }.toSet()
        prefs.edit().putStringSet(ADDED_DEVICES_KEY, encoded).apply()
    }

    private fun saveSavedColors(colors: List<RgbColor>) {
        val encoded = colors.joinToString(ITEMS_DELIMITER) { color ->
            listOf(color.red.toString(), color.green.toString(), color.blue.toString())
                .joinToString(DEVICE_PARTS_DELIMITER)
        }
        prefs.edit().putString(SAVED_COLORS_KEY, encoded).apply()
    }

    private fun loadAddedDevices(): List<ClassicBluetoothDevice> {
        return prefs.getStringSet(ADDED_DEVICES_KEY, emptySet()).orEmpty()
            .mapNotNull { entry ->
                val parts = entry.split(DEVICE_PARTS_DELIMITER)
                if (parts.size != 3) {
                    null
                } else {
                    ClassicBluetoothDevice(
                        name = parts[0],
                        address = parts[1],
                        bondState = parts[2].toIntOrNull() ?: BluetoothDevice.BOND_NONE
                    )
                }
            }
            .sortedBy { it.name.lowercase() }
    }

    private fun loadSavedColors(): List<RgbColor> {
        return prefs.getString(SAVED_COLORS_KEY, "")?.split(ITEMS_DELIMITER).orEmpty()
            .filter { it.isNotBlank() }
            .mapNotNull { entry ->
                val parts = entry.split(DEVICE_PARTS_DELIMITER)
                if (parts.size != 3) {
                    null
                } else {
                    val red = parts[0].toIntOrNull()
                    val green = parts[1].toIntOrNull()
                    val blue = parts[2].toIntOrNull()
                    if (red == null || green == null || blue == null) {
                        null
                    } else {
                        RgbColor(red, green, blue)
                    }
                }
            }
            .takeLast(MAX_SAVED_COLORS)
    }

    private fun bondStateLabel(bondState: Int): String {
        return when (bondState) {
            BluetoothDevice.BOND_BONDED -> "Paired"
            BluetoothDevice.BOND_BONDING -> "Pairing"
            else -> "Not paired"
        }
    }

    private fun parseHexColor(input: String): RgbColor? {
        val normalized = input
            .removePrefix("#")
            .filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }

        if (normalized.length != 6) {
            return null
        }

        val colorInt = normalized.toIntOrNull(16) ?: return null
        return RgbColor(
            red = (colorInt shr 16) and 0xFF,
            green = (colorInt shr 8) and 0xFF,
            blue = colorInt and 0xFF
        )
    }

    private fun String.toColorChannelOrNull(): Int? {
        if (isBlank()) {
            return null
        }
        return toIntOrNull()?.takeIf { it in 0..255 }
    }

    private fun RgbColor.toHexString(): String {
        return "%02X%02X%02X".format(red, green, blue)
    }

    private fun RgbColor.toHsv(): FloatArray {
        val hsv = FloatArray(3)
        AndroidColor.RGBToHSV(red, green, blue, hsv)
        return hsv
    }

    @Composable
    private fun outlinedFieldColors() = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
    )

    private fun Color.toRgbColor(): RgbColor {
        return RgbColor(
            red = (red * 255f).roundToInt().coerceIn(0, 255),
            green = (green * 255f).roundToInt().coerceIn(0, 255),
            blue = (blue * 255f).roundToInt().coerceIn(0, 255)
        )
    }
}