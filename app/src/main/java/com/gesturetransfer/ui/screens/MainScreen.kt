package com.gesturetransfer.ui.screens

import android.content.Intent
import android.provider.Settings
import com.gesturetransfer.service.capture.GlobalScreenshotService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.gesturetransfer.model.*
import com.gesturetransfer.viewmodel.MainViewModel
import kotlinx.coroutines.delay

/**
 * Single unified screen — no manual role selection.
 *
 * ✊ FIST      → captures screen and sends to all connected peers
 * 🖐 OPEN_PALM → signals ready to receive / resets state
 *
 * Both devices advertise AND discover simultaneously so they find
 * each other automatically.
 */
@Composable
fun MainScreen(
    viewModel: MainViewModel = hiltViewModel(),
    onNavigateToGallery: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Check if accessibility service is enabled periodically
    LaunchedEffect(Unit) {
        viewModel.startSession()
        while(true) {
            val isEnabled = GlobalScreenshotService.instance != null
            viewModel.updateAccessibilityStatus(isEnabled)
            delay(2000)
        }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.stopSession() }
    }

    val latestReceived = (uiState.transferState as? TransferState.ReceiveSuccess)?.screenshot

    Box(Modifier.fillMaxSize()) {

        // Use a state to keep track of the PreviewView so we can re-bind it on lifecycle changes
        var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

        // Re-bind camera whenever the app comes back to foreground (ON_START)
        // This is crucial because the background service might have unbound it.
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    previewViewRef?.let { pv ->
                        viewModel.getCameraManager().startCamera(
                            lifecycleOwner = lifecycleOwner,
                            previewView = pv,
                            lensFacing = CameraSelector.LENS_FACING_FRONT
                        )
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        // ── Camera Preview ──────────────────────────────────────────────────
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    previewViewRef = this
                    // Initial bind
                    viewModel.getCameraManager().startCamera(
                        lifecycleOwner = lifecycleOwner,
                        previewView = this,
                        lensFacing = CameraSelector.LENS_FACING_FRONT
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { /* No-op */ }
        )

        // ── Dark overlay ────────────────────────────────────────────────────
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.30f))
        )

        // ── Top bar ─────────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Connection pill
            ConnectionPill(
                peers = uiState.peers,
                status = uiState.connectionStatus
            )

            IconButton(onClick = onNavigateToGallery) {
                Icon(Icons.Default.PhotoLibrary, "Gallery", tint = Color.White)
            }
        }

        // ── Gesture Ring (centre) ───────────────────────────────────────────
        GestureRingDisplay(
            gesture = uiState.lastGesture,
            transferState = uiState.transferState,
            modifier = Modifier.align(Alignment.Center)
        )

        // ── Received screenshot card ────────────────────────────────────────
        AnimatedVisibility(
            visible = latestReceived != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            latestReceived?.let {
                ReceivedCard(
                    screenshot = it,
                    onDismiss = { viewModel.dismissReceivedScreenshot() },
                    onSave = { viewModel.saveToGallery(it) }
                )
            }
        }

        // ── Bottom hint panel / Permission prompt ───────────────────────────
        if (latestReceived == null) {
            Column(
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                if (!uiState.accessibilityServiceEnabled) {
                    PermissionCard(onGrant = {
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        context.startActivity(intent)
                    })
                }
                BottomHintPanel(
                    uiState = uiState,
                    onConnect = { viewModel.connectToPeer(it) },
                    onTrust = { viewModel.trustDevice(it) },
                    modifier = Modifier
                )
            }
        }
    }
}

@Composable
private fun PermissionCard(onGrant: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Accessibility Service Required",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                "To capture screenshots instantly without prompts, please enable 'GestureTransfer' in Accessibility Settings.",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onGrant) {
                Text("Open Settings")
            }
        }
    }
}

// ── Connection pill ─────────────────────────────────────────────────────────

@Composable
private fun ConnectionPill(peers: List<PeerDevice>, status: String) {
    val connected = peers.count { it.connectionState == ConnectionState.CONNECTED }
    val trustedConnected = peers.count { it.connectionState == ConnectionState.CONNECTED && it.isTrusted }
    val color = when {
        trustedConnected > 0 -> Color(0xFF4CAF50) // Green
        connected > 0 -> Color(0xFF2196F3)        // Blue
        else -> Color(0xFFFF9800)                 // Orange
    }

    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = 100.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.7f))
            .border(1.5.dp, color, RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = when {
                connected > 0 -> {
                    if (trustedConnected > 0) "$trustedConnected Trusted" else "$connected Connected"
                }
                status.isNotBlank() -> status
                else -> "Searching..."
            },
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
    }
}


@Composable
private fun DeviceItem(
    peer: PeerDevice,
    onConnect: (String) -> Unit,
    onTrust: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(peer.name, fontWeight = FontWeight.SemiBold)
            Text(
                text = when (peer.connectionState) {
                    ConnectionState.DISCOVERED -> "Not connected"
                    ConnectionState.CONNECTING -> "Connecting..."
                    ConnectionState.CONNECTED -> if (peer.isTrusted) "Trusted" else "Connected (Untrusted)"
                    else -> peer.connectionState.name
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
        
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (peer.connectionState == ConnectionState.DISCOVERED) {
                Button(onClick = { onConnect(peer.endpointId) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    Text("Connect", fontSize = 12.sp)
                }
            } else if (peer.connectionState == ConnectionState.CONNECTED && !peer.isTrusted) {
                Button(onClick = { onTrust(peer.endpointId) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    Text("Trust", fontSize = 12.sp)
                }
            }
        }
    }
}

// ── Central gesture ring ────────────────────────────────────────────────────

@Composable
private fun GestureRingDisplay(
    gesture: HandGesture,
    transferState: TransferState,
    modifier: Modifier = Modifier
) {
    val ringColor = when (gesture) {
        HandGesture.FIST      -> Color(0xFFE53935) // red — sending
        HandGesture.OPEN_PALM -> Color(0xFF43A047) // green — ready
        else                  -> Color.White.copy(alpha = 0.25f)
    }

    val pulse = rememberInfiniteTransition(label = "pulse")
    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (gesture != HandGesture.NONE) 1.12f else 1f,
        animationSpec = infiniteRepeatable(
            tween(700, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "scale"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(160.dp)
                .scale(scale)
                .clip(CircleShape)
                .border(3.dp, ringColor, CircleShape)
                .background(ringColor.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = when (gesture) {
                    HandGesture.FIST      -> "✊"
                    HandGesture.OPEN_PALM -> "🖐"
                    else                  -> "👁"
                },
                fontSize = 52.sp
            )
        }

        // Transfer state label
        AnimatedVisibility(visible = transferState !is TransferState.Idle) {
            val label = when (transferState) {
                is TransferState.CapturingScreen -> "Capturing screen..."
                is TransferState.Sending         -> {
                    val sendingState = transferState as TransferState.Sending
                    "Sending… ${sendingState.progressPercent}%"
                }
                is TransferState.SendSuccess     -> "✓ Sent!"
                is TransferState.ReceiveSuccess  -> "✓ Received!"
                is TransferState.Error           -> "⚠ ${transferState.message}"
                else                             -> ""
            }
            val labelColor = when (transferState) {
                is TransferState.Error -> Color(0xFFEF5350)
                is TransferState.SendSuccess, is TransferState.ReceiveSuccess -> Color(0xFF66BB6A)
                else -> Color.White
            }
            Text(
                label,
                color = labelColor,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
    }
}

// ── Bottom hint panel ───────────────────────────────────────────────────────

@Composable
private fun BottomHintPanel(
    uiState: MainViewModel.UiState, 
    onConnect: (String) -> Unit,
    onTrust: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var isExpanded by remember { mutableStateOf(false) }
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // DISCOVERY BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { isExpanded = !isExpanded }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val infiniteTransition = rememberInfiniteTransition(label = "pulse")
                val alpha by infiniteTransition.animateFloat(
                    initialValue = 0.3f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1000, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "alpha"
                )
                
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha))
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = if (uiState.peers.isNotEmpty()) "Found ${uiState.peers.size} devices nearby" else "Searching for devices...",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Icon(
                if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse" else "Expand"
            )
        }

        if (isExpanded || uiState.peers.any { it.connectionState == ConnectionState.DISCOVERED }) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                uiState.peers.forEach { peer ->
                    DeviceItem(peer, onConnect, onTrust)
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        // Gesture hint row
        Row(
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GestureHint(emoji = "✊", label = "Fist", sublabel = "Send screenshot")
            VerticalDivider(
                modifier = Modifier
                    .height(36.dp)
                    .width(1.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            GestureHint(emoji = "🖐", label = "Open Palm", sublabel = "Request from others")
        }

        Spacer(Modifier.height(4.dp))

        // Live gesture feedback
        val hint = when (uiState.lastGesture) {
            HandGesture.FIST      -> "✊ Fist detected — capturing & sending..."
            HandGesture.OPEN_PALM -> "🖐 Palm detected — requesting content..."
            else                  -> "Show your hand to the camera"
        }
        Text(
            hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun GestureHint(emoji: String, label: String, sublabel: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 28.sp)
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Text(
            sublabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
        )
    }
}

// ── Received screenshot card ────────────────────────────────────────────────

@Composable
private fun ReceivedCard(
    screenshot: ReceivedScreenshot,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Screenshot Received!", fontWeight = FontWeight.Bold)
                Text(
                    "From: ${screenshot.senderName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, "Dismiss")
            }
        }

        Spacer(Modifier.height(12.dp))

        AsyncImage(
            model = screenshot.bitmap,
            contentDescription = "Received screenshot",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(12.dp))
        )

        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text("Dismiss")
            }
            Button(onClick = onSave, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Save, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save")
            }
        }
    }
}
