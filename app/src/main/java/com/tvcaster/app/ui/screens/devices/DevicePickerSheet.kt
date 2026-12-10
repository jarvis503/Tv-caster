package com.tvcaster.app.ui.screens.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tvcaster.app.cast.CastDevice
import com.tvcaster.app.cast.CastState
import com.tvcaster.app.ui.components.AppBottomSheet
import com.tvcaster.app.ui.components.DeviceRow
import com.tvcaster.app.ui.components.EmptyState
import com.tvcaster.app.ui.theme.SheetCardShape
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicePickerSheet(
    castState: CastState,
    devices: List<CastDevice>,
    onSelectDevice: (CastDevice) -> Unit,
    onRetryDiscovery: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    val isScanning = castState is CastState.Scanning
    val isConnecting = castState is CastState.Connecting
    val connectedId = when (castState) {
        is CastState.Connected -> castState.device.id
        is CastState.Playing -> castState.device?.id
        else -> null
    }

    AppBottomSheet(
        title = "Cast to TV",
        onDismiss = onDismiss
    ) {
        if (isScanning || isConnecting) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.castCyan
                )
                Spacer(modifier = Modifier.width(Spacing.md))
                Text(
                    text = if (isConnecting) {
                        "Connecting to ${(castState as CastState.Connecting).device.name}..."
                    } else {
                        "Scanning for Google Cast and DLNA TVs..."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }

        if (castState is CastState.Error) {
            Surface(
                color = colors.drmRed.copy(alpha = 0.14f),
                shape = SheetCardShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = Spacing.sm)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = castState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.drmRed,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRetryDiscovery) {
                        Text("Retry", color = colors.glowAmber)
                    }
                }
            }
        }

        if (devices.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Tv,
                title = if (isScanning) "Searching for TVs..." else "No TVs found",
                subtitle = "Make sure your phone and TV are connected to the same Wi-Fi network.",
                actionLabel = if (isScanning) null else "Scan again",
                onAction = if (isScanning) null else onRetryDiscovery
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                items(devices, key = { "${it.protocol.name}:${it.id}" }) { device ->
                    DeviceRow(
                        device = device,
                        isConnected = device.id == connectedId,
                        onClick = { onSelectDevice(device) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(Spacing.md))

        Surface(
            color = colors.surfaceHigh,
            shape = SheetCardShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                Text(
                    text = "Not seeing your TV?",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Text(
                    text = "• Connect your phone and TV to the same Wi-Fi network.\n" +
                        "• Turn off any VPN or private DNS on your phone.\n" +
                        "• Avoid guest Wi-Fi networks that isolate devices.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }
    }
}
