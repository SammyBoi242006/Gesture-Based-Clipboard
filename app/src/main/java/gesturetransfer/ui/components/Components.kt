package com.gesturetransfer.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gesturetransfer.model.*
import com.gesturetransfer.ui.theme.ErrorRed
import com.gesturetransfer.ui.theme.SuccessGreen
import com.gesturetransfer.ui.theme.WarnOrange

// ─────────────────────────────────────────────────────────────────────────────
// GestureRing — animated circle that pulses on gesture detection
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun GestureRing(
    gesture: HandGesture,
    confidence: Float,
    modifier: Modifier = Modifier,
    ringSize: Dp = 160.dp
) {
    val active = gesture != HandGesture.NONE
    val color = when (gesture) {
        HandGesture.PINCH     -> MaterialTheme.colorScheme.primary
        HandGesture.FIST      -> MaterialTheme.colorScheme.secondary
        HandGesture.OPEN_PALM -> WarnOrange
        HandGesture.NONE      -> Color.White.copy(alpha = 0.4f)
    }

    val infiniteTransition = rememberInfiniteTransition(label = "ring")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (active) 1.12f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val borderAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0.5f,
        animationSpec = tween(300),
        label = "alpha"
    )

    Box(
        modifier = modifier.size(ringSize).scale(pulseScale),
        contentAlignment = Alignment.Center
    ) {
        // Outer glow ring
        Box(
            Modifier
                .size(ringSize)
                .clip(CircleShape)
                .border(3.dp, color.copy(alpha = borderAlpha), CircleShape)
        )

        // Inner smaller ring
        Box(
            Modifier
                .size(ringSize * 0.7f)
                .clip(CircleShape)
                .border(1.5.dp, color.copy(alpha = borderAlpha * 0.5f), CircleShape)
        )

        // Center dot + emoji
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when (gesture) {
                    HandGesture.PINCH     -> "👌"
                    HandGesture.FIST      -> "✊"
                    HandGesture.OPEN_PALM -> "🖐"
                    HandGesture.NONE      -> "✋"
                },
                style = MaterialTheme.typography.headlineMedium
            )
            if (active) {
                Text(
                    text = "${(confidence * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = color
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// TransferStatusBanner
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun TransferStatusBanner(transferState: TransferState) {
    val (icon, text, color) = when (transferState) {
        TransferState.Idle            -> Triple(Icons.Default.Info, "Waiting for gesture...", MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        TransferState.CapturingScreen -> Triple(Icons.Default.Screenshot, "Capturing screen...", MaterialTheme.colorScheme.primary)
        is TransferState.Sending      -> Triple(Icons.Default.Upload, "Sending ${transferState.progressPercent}%...", MaterialTheme.colorScheme.primary)
        is TransferState.Receiving    -> Triple(Icons.Default.Download, "Receiving ${transferState.progressPercent}%...", MaterialTheme.colorScheme.secondary)
        is TransferState.SendSuccess  -> Triple(Icons.Default.CheckCircle, "Sent successfully!", SuccessGreen)
        is TransferState.ReceiveSuccess -> Triple(Icons.Default.CheckCircle, "Screenshot received!", SuccessGreen)
        is TransferState.Error        -> Triple(Icons.Default.Error, transferState.message, ErrorRed)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.1f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (transferState is TransferState.Sending || transferState is TransferState.Receiving ||
            transferState is TransferState.CapturingScreen) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = color
            )
        } else {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// PeerStatusRow
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PeerStatusRow(
    peers: List<PeerDevice>,
    connectionStatus: String
) {
    val connectedCount = peers.count { it.connectionState == ConnectionState.CONNECTED }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (connectedCount > 0) SuccessGreen else WarnOrange)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                connectionStatus,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
        }

        if (connectedCount > 0) {
            Text(
                "$connectedCount device${if (connectedCount > 1) "s" else ""} connected",
                style = MaterialTheme.typography.labelSmall,
                color = SuccessGreen
            )
        }
    }
}
