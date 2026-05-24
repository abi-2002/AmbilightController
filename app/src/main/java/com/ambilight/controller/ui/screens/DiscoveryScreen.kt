package com.ambilight.controller.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.BluetoothDisabled
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ambilight.controller.BluetoothConnectionState
import com.ambilight.controller.ClassicBluetoothDevice
import kotlinx.coroutines.flow.StateFlow

@Composable
fun DiscoveryScreen(
    discoveredDevices: StateFlow<List<ClassicBluetoothDevice>>,
    addedDevices: StateFlow<List<ClassicBluetoothDevice>>,
    connectionState: StateFlow<BluetoothConnectionState>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onStopDiscovery: () -> Unit,
    onAddDevice: (ClassicBluetoothDevice) -> Unit,
    bondStateLabel: (Int) -> String
) {
    val discoveredDevicesValue by discoveredDevices.collectAsState()
    val addedDevicesValue by addedDevices.collectAsState()
    val connectionStateValue by connectionState.collectAsState()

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
                Text(if (connectionStateValue.isScanning) "Scanning..." else "Discover")
            }

            OutlinedButton(
                onClick = onStopDiscovery,
                enabled = connectionStateValue.isScanning,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.BluetoothDisabled, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Stop")
            }
        }

        Text(
            text = connectionStateValue.status,
            style = MaterialTheme.typography.bodyMedium
        )

        if (discoveredDevicesValue.isEmpty()) {
            Text(
                text = "No devices discovered yet. Start discovery and make sure the target device is pairable or already paired.",
                style = MaterialTheme.typography.bodyLarge
            )
        } else {
            discoveredDevicesValue.forEach { device ->
                val alreadyAdded = addedDevicesValue.any { it.address == device.address }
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