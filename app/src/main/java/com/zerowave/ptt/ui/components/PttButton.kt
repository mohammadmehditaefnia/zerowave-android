package com.zerowave.ptt.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowave.ptt.model.RadioState
import com.zerowave.ptt.ui.theme.CoralTransmit
import com.zerowave.ptt.ui.theme.CyanPulse
import com.zerowave.ptt.ui.theme.EmeraldSecure
import com.zerowave.ptt.ui.theme.ObsidianBg
import com.zerowave.ptt.ui.theme.SurfaceElevated

@Composable
fun PttButton(
    radioState: RadioState,
    audioLevel: Float,
    pttLockEnabled: Boolean,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val infinite = rememberInfiniteTransition(label = "radar")

    val radarPulse by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.38f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )

    val smoothLevel by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(80),
        label = "audioLevel"
    )

    val accentColor by animateColorAsState(
        targetValue = when (radioState) {
            RadioState.TRANSMITTING -> CoralTransmit
            RadioState.RECEIVING -> EmeraldSecure
            RadioState.IDLE -> CyanPulse
        },
        animationSpec = tween(220),
        label = "accent"
    )

    val scale by animateFloatAsState(
        targetValue = if (radioState == RadioState.TRANSMITTING) 0.94f else 1f,
        animationSpec = tween(120),
        label = "scale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(260.dp)
    ) {
        // Animated outer sonar & audio-reactive rings
        Canvas(modifier = Modifier.size(260.dp)) {
            val baseRadius = size.minDimension * 0.34f
            val active = radioState != RadioState.IDLE

            if (active) {
                val ringRadius = baseRadius * radarPulse
                val alpha = ((1.38f - radarPulse) / 0.53f).coerceIn(0f, 0.45f)
                drawCircle(
                    color = accentColor.copy(alpha = alpha),
                    radius = ringRadius
                )
            }

            // Real-time audio RMS aura
            val levelRadius = baseRadius + (size.minDimension * 0.14f * smoothLevel)
            drawCircle(
                color = accentColor.copy(alpha = if (active) 0.24f else 0.08f),
                radius = levelRadius
            )
        }

        // Core tactile PTT button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(176.dp)
                .scale(scale)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (radioState == RadioState.IDLE) 0.22f else 0.42f),
                            SurfaceElevated,
                            ObsidianBg
                        )
                    )
                )
                .border(
                    width = if (radioState == RadioState.IDLE) 2.5.dp else 4.dp,
                    color = accentColor,
                    shape = CircleShape
                )
                .pointerInput(pttLockEnabled, radioState) {
                    detectTapGestures(
                        onPress = {
                            if (pttLockEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (radioState == RadioState.TRANSMITTING) {
                                    onPressEnd()
                                } else {
                                    onPressStart()
                                }
                                tryAwaitRelease()
                            } else {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onPressStart()
                                tryAwaitRelease()
                                onPressEnd()
                            }
                        }
                    )
                }
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = when (radioState) {
                        RadioState.TRANSMITTING -> Icons.Rounded.GraphicEq
                        RadioState.RECEIVING -> Icons.Rounded.VolumeUp
                        RadioState.IDLE -> Icons.Rounded.Mic
                    },
                    contentDescription = "Push to talk",
                    tint = accentColor,
                    modifier = Modifier.size(52.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when {
                        radioState == RadioState.TRANSMITTING -> "ON AIR"
                        radioState == RadioState.RECEIVING -> "RECEIVING"
                        pttLockEnabled -> "TAP TO TALK"
                        else -> "HOLD TO TALK"
                    },
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    letterSpacing = 1.2.sp
                )
            }
        }
    }
}
