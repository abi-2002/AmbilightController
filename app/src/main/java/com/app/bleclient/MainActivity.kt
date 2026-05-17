package com.app.bleclient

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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.BluetoothDisabled
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.app.bleclient.ui.theme.BLEClientTheme
import kotlinx.coroutines.delay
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
                onNewDeviceClick = {
                    currentScreen = AppScreen.Discovery
                    discoverDevicesIfPermitted()
                },
                onDeviceClick = { device ->
                    currentScreen = AppScreen.DeviceControl(device)
                }
            )

            AppScreen.Discovery -> DiscoveryScreen(
                onBack = {
                    stopDiscoveryIfPermitted()
                    currentScreen = AppScreen.Home
                },
                onRefresh = { discoverDevicesIfPermitted() },
                onAddDevice = { device -> addDevice(device) }
            )

            is AppScreen.DeviceControl -> DeviceControlScreen(
                device = screen.device,
                onBack = {
                    disconnectIfPermitted()
                    currentScreen = AppScreen.Home
                }
            )
        }
    }

    @Composable
    private fun HomeScreen(
        onNewDeviceClick: () -> Unit,
        onDeviceClick: (ClassicBluetoothDevice) -> Unit
    ) {
        val addedDevices by bluetoothViewModel.addedDevices.collectAsState()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(WindowInsets.systemBars.asPaddingValues())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Ambilight Controller",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Added Devices",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onNewDeviceClick) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add device")
                }
            }

            if (addedDevices.isEmpty()) {
                Text(
                    text = "No devices added yet. Use New Device to discover and save one.",
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                addedDevices.forEach { device ->
                    var offsetX by remember { mutableStateOf(0f) }
                    val deleteThreshold = -68f
                    val maxoffsetX = -136f

                    Box(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .matchParentSize()

                        ) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {

                                    IconButton(
                                        onClick = { removeDevice(device.address) }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Delete,
                                            contentDescription = "Delete",
                                            tint = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }

                                }
                            }
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset { IntOffset(offsetX.roundToInt(), 0) }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            offsetX = if (offsetX > deleteThreshold)
                                                0f
                                            else
                                                maxoffsetX
                                        },
                                        onDragCancel = {
                                            offsetX = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val newOffset = offsetX + dragAmount.x
                                            offsetX = newOffset.coerceIn(maxoffsetX, 0f)
                                        }
                                    )
                                }
                                .clickable { onDeviceClick(device) },
                            shape = RoundedCornerShape(24.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                Icon(
                                    imageVector = Icons.Outlined.BluetoothConnected,
                                    contentDescription = null
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DiscoveryScreen(
        onBack: () -> Unit,
        onRefresh: () -> Unit,
        onAddDevice: (ClassicBluetoothDevice) -> Unit
    ) {
        val discoveredDevices by bluetoothViewModel.discoveredDevices.collectAsState()
        val addedDevices by bluetoothViewModel.addedDevices.collectAsState()
        val connectionState by bluetoothViewModel.connectionState.collectAsState()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(WindowInsets.systemBars.asPaddingValues())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TopBar(
                title = "Add Device",
                onBack = onBack
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRefresh,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.BluetoothSearching, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (connectionState.isScanning) "Scanning..." else "Discover")
                }

                OutlinedButton(
                    onClick = { stopDiscoveryIfPermitted() },
                    enabled = connectionState.isScanning,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.BluetoothDisabled, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Stop")
                }
            }

            Text(
                text = connectionState.status,
                style = MaterialTheme.typography.bodyMedium
            )

            if (discoveredDevices.isEmpty()) {
                Text(
                    text = "No devices discovered yet. Start discovery and make sure the target device is pairable or already paired.",
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                discoveredDevices.forEach { device ->
                    val alreadyAdded = addedDevices.any { it.address == device.address }
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = bondStateLabel(device.bondState),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Button(
                                onClick = { onAddDevice(device) },
                                enabled = !alreadyAdded
                            ) {
                                Text(if (alreadyAdded) "Added" else "Add")
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DeviceControlScreen(
        device: ClassicBluetoothDevice,
        onBack: () -> Unit
    ) {
        val connectionState by bluetoothViewModel.connectionState.collectAsState()
        var brightness by rememberSaveable(device.address) { mutableFloatStateOf(20f) }
        var hue by rememberSaveable(device.address) { mutableFloatStateOf(120f) }
        var saturation by rememberSaveable(device.address) { mutableFloatStateOf(0.93f) }
        var value by rememberSaveable(device.address) { mutableFloatStateOf(0.87f) }
        var hexInput by rememberSaveable(device.address) { mutableStateOf("0FD906") }
        var redInput by rememberSaveable(device.address) { mutableStateOf("15") }
        var greenInput by rememberSaveable(device.address) { mutableStateOf("217") }
        var blueInput by rememberSaveable(device.address) { mutableStateOf("6") }
        var pendingSend by remember(device.address) { mutableStateOf(false) }

        val selectedColor = remember(hue, saturation, value) {
            Color.hsv(hue, saturation, value)
        }
        val rgb = selectedColor.toRgbColor()

        LaunchedEffect(device.address) {
            connectToDeviceIfPermitted(device)
        }

        LaunchedEffect(rgb.red, rgb.green, rgb.blue) {
            hexInput = rgb.toHexString()
            redInput = rgb.red.toString()
            greenInput = rgb.green.toString()
            blueInput = rgb.blue.toString()
        }

        LaunchedEffect(
            pendingSend,
            brightness,
            rgb.red,
            rgb.green,
            rgb.blue,
            connectionState.isConnected,
            connectionState.deviceAddress
        ) {
            if (!pendingSend) {
                return@LaunchedEffect
            }

            delay(1000)
            if (connectionState.isConnected && connectionState.deviceAddress == device.address) {
                sendFrameIfPermitted(
                    brightness = brightness.roundToInt(),
                    color = rgb
                )
            }
            pendingSend = false
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(WindowInsets.systemBars.asPaddingValues())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TopBar(
                title = device.name,
                connectionState = connectionState,
                device = device,
                onBack = onBack
            )

            ColorControlCard(
                selectedColor = selectedColor,
                hue = hue,
                saturation = saturation,
                value = value,
                brightness = brightness,
                rgb = rgb,
                enabled = connectionState.isConnected && connectionState.deviceAddress == device.address,
                savedColors = savedColors,
                hexInput = hexInput,
                redInput = redInput,
                greenInput = greenInput,
                blueInput = blueInput,
                onBrightnessChange = {
                    brightness = it
                    pendingSend = true
                },
                onColorChange = { nextHue, nextSaturation, nextValue ->
                    hue = nextHue
                    saturation = nextSaturation
                    value = nextValue
                    pendingSend = true
                },
                onHexInputChange = { input ->
                    hexInput = input
                    parseHexColor(input)?.let { parsed ->
                        val hsv = parsed.toHsv()
                        hue = hsv[0]
                        saturation = hsv[1]
                        value = hsv[2]
                        pendingSend = true
                    }
                },
                onRedInputChange = { input ->
                    redInput = input
                    val red = input.toColorChannelOrNull()
                    val green = greenInput.toColorChannelOrNull()
                    val blue = blueInput.toColorChannelOrNull()
                    if (red != null && green != null && blue != null) {
                        val hsv = RgbColor(red, green, blue).toHsv()
                        hue = hsv[0]
                        saturation = hsv[1]
                        value = hsv[2]
                        pendingSend = true
                    }
                },
                onGreenInputChange = { input ->
                    greenInput = input
                    val red = redInput.toColorChannelOrNull()
                    val green = input.toColorChannelOrNull()
                    val blue = blueInput.toColorChannelOrNull()
                    if (red != null && green != null && blue != null) {
                        val hsv = RgbColor(red, green, blue).toHsv()
                        hue = hsv[0]
                        saturation = hsv[1]
                        value = hsv[2]
                        pendingSend = true
                    }
                },
                onBlueInputChange = { input ->
                    blueInput = input
                    val red = redInput.toColorChannelOrNull()
                    val green = greenInput.toColorChannelOrNull()
                    val blue = input.toColorChannelOrNull()
                    if (red != null && green != null && blue != null) {
                        val hsv = RgbColor(red, green, blue).toHsv()
                        hue = hsv[0]
                        saturation = hsv[1]
                        value = hsv[2]
                        pendingSend = true
                    }
                },
                onSaveColorClick = {
                    saveGlobalColor(rgb)
                },
                onSavedColorClick = { savedColor ->
                    val hsv = savedColor.toHsv()
                    hue = hsv[0]
                    saturation = hsv[1]
                    value = hsv[2]
                    pendingSend = true
                }
            )
        }
    }

    @Composable
    private fun TopBar(
        title: String,
        connectionState: BluetoothConnectionState? = null,
        device: ClassicBluetoothDevice? = null,
        onBack: () -> Unit
    ) {
        val isConnected = connectionState?.isConnected == true &&
            connectionState.deviceAddress == device?.address
        val isConnecting = connectionState?.isConnecting == true &&
            connectionState.deviceAddress == device?.address

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
            }

            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.weight(1f))

            if (isConnecting || isConnected) {
                val pillText = if (isConnected) "Connected" else "Connecting"
                val pillIcon = if (isConnected) {
                    Icons.Outlined.BluetoothConnected
                } else {
                    Icons.AutoMirrored.Outlined.BluetoothSearching
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = pillIcon,
                            contentDescription = pillText,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = pillText,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun ColorControlCard(
        selectedColor: Color,
        hue: Float,
        saturation: Float,
        value: Float,
        brightness: Float,
        rgb: RgbColor,
        enabled: Boolean,
        savedColors: List<RgbColor>,
        hexInput: String,
        redInput: String,
        greenInput: String,
        blueInput: String,
        onBrightnessChange: (Float) -> Unit,
        onColorChange: (Float, Float, Float) -> Unit,
        onHexInputChange: (String) -> Unit,
        onRedInputChange: (String) -> Unit,
        onGreenInputChange: (String) -> Unit,
        onBlueInputChange: (String) -> Unit,
        onSaveColorClick: () -> Unit,
        onSavedColorClick: (RgbColor) -> Unit
    ) {
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Palette, contentDescription = null)
                    Text(
                        text = "Color Frame",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(64.dp)) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawRoundRect(
                                color = selectedColor,
                                cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StyledOutlinedTextField(
                            value = hexInput,
                            onValueChange = onHexInputChange,
                            label = "Hex",
                            prefix = "#",
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StyledOutlinedTextField(
                                value = redInput,
                                onValueChange = onRedInputChange,
                                label = "R",
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            StyledOutlinedTextField(
                                value = greenInput,
                                onValueChange = onGreenInputChange,
                                label = "G",
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            StyledOutlinedTextField(
                                value = blueInput,
                                onValueChange = onBlueInputChange,
                                label = "B",
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Frame brightness")
                        Text(brightness.roundToInt().toString())
                    }
                    Slider(
                        value = brightness,
                        onValueChange = onBrightnessChange,
                        valueRange = 0f..255f,
                        steps = 254
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Saved colors",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(onClick = onSaveColorClick) {
                        Icon(Icons.Outlined.AddCircle, contentDescription = null)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    savedColors.forEach { savedColor ->
                        ColorTile(
                            color = savedColor,
                            selected = savedColor == rgb,
                            onClick = { onSavedColorClick(savedColor) }
                        )
                    }
                    repeat((MAX_SAVED_COLORS - savedColors.size).coerceAtLeast(0)) {
                        EmptyColorTile()
                    }
                }

                SaturationValuePicker(
                    hue = hue,
                    saturation = saturation,
                    value = value,
                    onSelectionChange = { nextSaturation, nextValue ->
                        onColorChange(hue, nextSaturation, nextValue)
                    }
                )

                HueSlider(
                    hue = hue,
                    onHueChange = { nextHue ->
                        onColorChange(nextHue, saturation, value)
                    }
                )

                if (!enabled) {
                    Text(
                        text = "Connect to the device to start sending color updates automatically.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }

    @Composable
    private fun SaturationValuePicker(
        hue: Float,
        saturation: Float,
        value: Float,
        onSelectionChange: (Float, Float) -> Unit
    ) {
        var canvasSize by remember { mutableStateOf(IntSize.Zero) }

        fun updateSelection(offset: Offset) {
            if (canvasSize.width == 0 || canvasSize.height == 0) {
                return
            }

            val nextSaturation = (offset.x / canvasSize.width.toFloat()).coerceIn(0f, 1f)
            val nextValue = (1f - (offset.y / canvasSize.height.toFloat())).coerceIn(0f, 1f)
            onSelectionChange(nextSaturation, nextValue)
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .onSizeChanged { canvasSize = it }
                .pointerInput(hue) {
                    detectDragGestures(
                        onDragStart = { updateSelection(it) },
                        onDrag = { change, _ ->
                            updateSelection(change.position)
                            change.consume()
                        }
                    )
                }
        ) {
            drawRoundRect(
                color = Color.hsv(hue, 1f, 1f),
                cornerRadius = CornerRadius(24f, 24f)
            )
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(Color.White, Color.Transparent)),
                cornerRadius = CornerRadius(24f, 24f)
            )
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)),
                cornerRadius = CornerRadius(24f, 24f)
            )

            val marker = Offset(
                x = saturation * size.width,
                y = (1f - value) * size.height
            )

            drawCircle(
                color = Color.White,
                radius = 14.dp.toPx(),
                center = marker,
                style = Stroke(width = 4.dp.toPx())
            )
            drawCircle(
                color = Color.Black,
                radius = 16.dp.toPx(),
                center = marker,
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }

    @Composable
    private fun HueSlider(
        hue: Float,
        onHueChange: (Float) -> Unit
    ) {
        var canvasSize by remember { mutableStateOf(IntSize.Zero) }

        fun updateHue(offset: Offset) {
            if (canvasSize.width == 0) {
                return
            }

            val nextHue = ((offset.x / canvasSize.width.toFloat()) * 360f).coerceIn(0f, 360f)
            onHueChange(nextHue)
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { updateHue(it) },
                        onDrag = { change, _ ->
                            updateHue(change.position)
                            change.consume()
                        }
                    )
                }
        ) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.Red,
                        Color.Yellow,
                        Color.Green,
                        Color.Cyan,
                        Color.Blue,
                        Color.Magenta,
                        Color.Red
                    )
                ),
                cornerRadius = CornerRadius(18f, 18f)
            )

            val markerX = (hue / 360f) * size.width
            drawCircle(
                color = Color.White,
                radius = 12.dp.toPx(),
                center = Offset(markerX, size.height / 2f),
                style = Stroke(width = 4.dp.toPx())
            )
            drawCircle(
                color = Color.Black,
                radius = 14.dp.toPx(),
                center = Offset(markerX, size.height / 2f),
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }

    @Composable
    private fun ColorTile(
        color: RgbColor,
        selected: Boolean,
        onClick: () -> Unit
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(
                    color = Color(
                        red = color.red / 255f,
                        green = color.green / 255f,
                        blue = color.blue / 255f
                    ),
                    shape = RoundedCornerShape(12.dp)
                )
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    shape = RoundedCornerShape(12.dp)
                )
                .clickable(onClick = onClick)
        )
    }

    @Composable
    private fun EmptyColorTile() {
        Box(
            modifier = Modifier
                .size(36.dp)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp)
                )
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun StyledOutlinedTextField(
        value: String,
        onValueChange: (String) -> Unit,
        label: String,
        modifier: Modifier = Modifier,
        prefix: String? = null,
        singleLine: Boolean = true
    ) {
        val interactionSource = remember { MutableInteractionSource() }
        val colors = outlinedFieldColors()
        val shape = RoundedCornerShape(18.dp)

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            singleLine = singleLine,
            interactionSource = interactionSource,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface
            ),
            decorationBox = { innerTextField ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value = value,
                    innerTextField = innerTextField,
                    enabled = true,
                    singleLine = singleLine,
                    visualTransformation = VisualTransformation.None,
                    interactionSource = interactionSource,
                    isError = false,
                    label = { Text(label) },
                    prefix = if (prefix != null) {
                        { Text(prefix) }
                    } else {
                        null
                    },
                    colors = colors,
                    contentPadding = OutlinedTextFieldDefaults.contentPadding(),
                    container = {
                        OutlinedTextFieldDefaults.Container(
                            enabled = true,
                            isError = false,
                            interactionSource = interactionSource,
                            colors = colors,
                            shape = shape,
                            focusedBorderThickness = OutlinedTextFieldDefaults.FocusedBorderThickness + 1.dp,
                            unfocusedBorderThickness = OutlinedTextFieldDefaults.UnfocusedBorderThickness + 1.dp
                        )
                    }
                )
            }
        )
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
