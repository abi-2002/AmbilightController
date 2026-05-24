package com.ambilight.controller.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ambilight.controller.BluetoothConnectionState
import com.ambilight.controller.ClassicBluetoothDevice
import com.ambilight.controller.RgbColor
import com.ambilight.controller.parseHexColor
import com.ambilight.controller.toColorChannelOrNull
import com.ambilight.controller.toHsv
import com.ambilight.controller.toHexString
import com.ambilight.controller.toRgbColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

@Composable
fun DeviceControlScreen(
    device: ClassicBluetoothDevice,
    connectionState: StateFlow<BluetoothConnectionState>,
    savedColors: List<RgbColor>,
    onBack: () -> Unit,
    onConnect: (ClassicBluetoothDevice) -> Unit,
    onSendFrame: (Int, RgbColor) -> Unit,
    onSaveColor: (RgbColor) -> Unit
) {
    val connectionStateValue by connectionState.collectAsState()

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
        onConnect(device)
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
        connectionStateValue.isConnected,
        connectionStateValue.deviceAddress
    ) {
        if (!pendingSend) {
            return@LaunchedEffect
        }

        delay(1000)
        if (connectionStateValue.isConnected && connectionStateValue.deviceAddress == device.address) {
            onSendFrame(
                brightness.roundToInt(),
                rgb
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
            connectionState = connectionStateValue,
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
            enabled = connectionStateValue.isConnected && connectionStateValue.deviceAddress == device.address,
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
                onSaveColor(rgb)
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
                repeat((6 - savedColors.size).coerceAtLeast(0)) {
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
    val colors = OutlinedTextFieldDefaults.colors()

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
                label = { Text(label) },
                prefix = prefix?.let { { Text(it) } },
                enabled = true,
                singleLine = singleLine,
                visualTransformation = VisualTransformation.None,
                interactionSource = interactionSource,
                colors = colors
            )
        }
    )
}