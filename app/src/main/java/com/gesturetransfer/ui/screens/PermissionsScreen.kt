package com.gesturetransfer.ui.screens

import android.Manifest
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.accompanist.permissions.*

data class PermissionItem(
    val title: String,
    val rationale: String,
    val icon: ImageVector,
    val permissions: List<String>
)

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun PermissionsScreen(onAllGranted: () -> Unit) {

    val permissionItems = buildList {
        add(PermissionItem(
            title = "Camera",
            rationale = "Required to detect hand gestures using your front camera",
            icon = Icons.Default.CameraAlt,
            permissions = listOf(Manifest.permission.CAMERA)
        ))
        add(PermissionItem(
            title = "Location",
            rationale = "Required by Nearby Connections to discover nearby devices",
            icon = Icons.Default.LocationOn,
            permissions = listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        ))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(PermissionItem(
                title = "Bluetooth",
                rationale = "Required to connect with nearby devices over Bluetooth",
                icon = Icons.Default.Bluetooth,
                permissions = listOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE
                )
            ))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(PermissionItem(
                title = "Nearby Wi-Fi",
                rationale = "Required for high-speed local Wi-Fi device discovery",
                icon = Icons.Default.Wifi,
                permissions = listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            ))
        }
    }

    val allPermissions = permissionItems.flatMap { it.permissions }
    val multiplePermissionsState = rememberMultiplePermissionsState(allPermissions)

    LaunchedEffect(multiplePermissionsState.allPermissionsGranted) {
        if (multiplePermissionsState.allPermissionsGranted) {
            onAllGranted()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(48.dp))

        Icon(
            imageVector = Icons.Default.PanTool,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp)
        )

        Spacer(Modifier.height(16.dp))

        Text(
            "GestureTransfer",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            "Transfer screenshots with a wave of your hand",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
        )

        Spacer(Modifier.height(40.dp))

        Text(
            "Permissions Required",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.Start)
        )

        Spacer(Modifier.height(16.dp))

        permissionItems.forEach { item ->
            val granted = item.permissions.all { perm ->
                multiplePermissionsState.permissions
                    .find { it.permission == perm }
                    ?.status?.isGranted == true
            }
            PermissionRow(item = item, granted = granted)
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = { multiplePermissionsState.launchMultiplePermissionRequest() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            enabled = !multiplePermissionsState.allPermissionsGranted
        ) {
            Text(
                if (multiplePermissionsState.allPermissionsGranted) "All Granted ✓"
                else "Grant Permissions"
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PermissionRow(item: PermissionItem, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            modifier = Modifier.size(28.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, fontWeight = FontWeight.Medium)
            Text(
                item.rationale,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }
        Spacer(Modifier.width(8.dp))
        AnimatedContent(targetState = granted, label = "granted") { isGranted ->
            Icon(
                imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isGranted) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
            )
        }
    }
}
