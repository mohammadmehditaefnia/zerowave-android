package com.zerowave.ptt.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowave.ptt.model.RadioState
import com.zerowave.ptt.model.SessionUiState
import com.zerowave.ptt.model.TalkTarget
import com.zerowave.ptt.ui.components.PttButton
import com.zerowave.ptt.ui.theme.AmberWarn
import com.zerowave.ptt.ui.theme.CoralTransmit
import com.zerowave.ptt.ui.theme.CyanPulse
import com.zerowave.ptt.ui.theme.EmeraldSecure
import com.zerowave.ptt.ui.theme.SurfaceDark
import com.zerowave.ptt.ui.theme.SurfaceElevated
import com.zerowave.ptt.ui.theme.TextMuted
import com.zerowave.ptt.ui.theme.TextPrimary

@Composable
fun RadioTab(
    state: SessionUiState,
    onPttDown: () -> Unit,
    onPttUp: () -> Unit,
    onToggleMute: () -> Unit,
    onTogglePttLock: () -> Unit,
    onToggleRogerBeep: () -> Unit,
    onOpenNetworkTab: () -> Unit,
    onOpenChatTab: () -> Unit
) {
    val latestMsg = state.messagesByTarget[state.activeTarget.targetKey]?.lastOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Active Target & Security Card
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenNetworkTab() }
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(CyanPulse.copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = when (state.activeTarget) {
                            is TalkTarget.Group -> Icons.Rounded.Group
                            is TalkTarget.Direct -> Icons.Rounded.Person
                        },
                        contentDescription = null,
                        tint = CyanPulse
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (state.activeTarget) {
                            is TalkTarget.Group -> "GROUP CHANNEL"
                            is TalkTarget.Direct -> "DIRECT 1-ON-1 (ECDH)"
                        },
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = state.activeTarget.displayTitle,
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // Security Badge
                Surface(
                    color = EmeraldSecure.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = EmeraldSecure,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = state.safetyFingerprint,
                            color = EmeraldSecure,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Live Radio Status Pill
        val statusColor = when (state.radioState) {
            RadioState.TRANSMITTING -> CoralTransmit
            RadioState.RECEIVING -> EmeraldSecure
            RadioState.IDLE -> CyanPulse
        }
        val statusText = when (state.radioState) {
            RadioState.TRANSMITTING -> "TX • Broadcasting encrypted audio..."
            RadioState.RECEIVING -> "RX • ${state.activeSpeakerName ?: "Peer"} is speaking"
            RadioState.IDLE -> "STANDBY • ${state.peers.size} peer(s) on LAN • ${state.localIp}"
        }

        Surface(
            color = statusColor.copy(alpha = 0.12f),
            shape = RoundedCornerShape(50),
            modifier = Modifier.padding(top = 8.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusText,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Center Ergonomic PTT Button
        PttButton(
            radioState = state.radioState,
            audioLevel = state.audioLevel,
            pttLockEnabled = state.pttLockEnabled,
            onPressStart = onPttDown,
            onPressEnd = onPttUp
        )

        // Quick Control Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            QuickToggleChip(
                icon = if (state.isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                label = if (state.isMuted) "Muted" else "Speaker",
                active = state.isMuted,
                activeColor = CoralTransmit,
                onClick = onToggleMute
            )
            QuickToggleChip(
                icon = Icons.Rounded.PushPin,
                label = if (state.pttLockEnabled) "Tap Mode" else "Hold Mode",
                active = state.pttLockEnabled,
                activeColor = AmberWarn,
                onClick = onTogglePttLock
            )
            QuickToggleChip(
                icon = if (state.rogerBeepEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                label = "Chirp",
                active = state.rogerBeepEnabled,
                activeColor = CyanPulse,
                onClick = onToggleRogerBeep
            )
        }

        // Ephemeral Chat Quick-Preview Bar
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenChatTab() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChatBubbleOutline,
                    contentDescription = null,
                    tint = CyanPulse,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (latestMsg != null) {
                        "${latestMsg.senderName}: ${latestMsg.text}"
                    } else {
                        "No ephemeral text yet — tap to open chat"
                    },
                    color = if (latestMsg != null) TextPrimary else TextMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun QuickToggleChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    Surface(
        color = if (active) activeColor.copy(alpha = 0.18f) else SurfaceElevated,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeColor else TextMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = if (active) TextPrimary else TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
