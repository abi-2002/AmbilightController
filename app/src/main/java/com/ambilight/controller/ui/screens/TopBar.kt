package com.ambilight.controller.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ambilight.controller.BluetoothConnectionState
import com.ambilight.controller.ClassicBluetoothDevice

@Composable
fun TopBar(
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
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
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
        }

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