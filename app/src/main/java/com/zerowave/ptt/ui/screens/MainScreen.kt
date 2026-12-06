package com.zerowave.ptt.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowave.ptt.AppVersion
import com.zerowave.ptt.model.ChannelRoom
import com.zerowave.ptt.model.PeerInfo
import com.zerowave.ptt.model.SessionUiState
import com.zerowave.ptt.ui.components.CallsignSetupDialog
import com.zerowave.ptt.ui.theme.CoralTransmit
import com.zerowave.ptt.ui.theme.CyanPulse
import com.zerowave.ptt.ui.theme.ObsidianBg
import com.zerowave.ptt.ui.theme.SurfaceDark
import com.zerowave.ptt.ui.theme.SurfaceElevated
import com.zerowave.ptt.ui.theme.TextMuted
import com.zerowave.ptt.ui.theme.TextPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: SessionUiState,
    onCompleteSetup: (String) -> Unit,
    onPttDown: () -> Unit,
    onPttUp: () -> Unit,
    onToggleMute: () -> Unit,
    onTogglePttLock: () -> Unit,
    onToggleRogerBeep: () -> Unit,
    onSelectChannel: (ChannelRoom) -> Unit,
    onSelectPeer: (PeerInfo) -> Unit,
    onSendText: (String) -> Unit,
    onClearChat: () -> Unit,
    onMarkRead: () -> Unit,
    onBurnSession: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    if (!state.isSetupComplete) {
        CallsignSetupDialog(
            initialCallsign = state.callsign,
            onConfirm = onCompleteSetup
        )
    }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBg),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "ZeroWave",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 20.sp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    color = SurfaceElevated,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = AppVersion.NAME,
                                        color = CyanPulse,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${state.callsign} • Zero-Storage LAN PTT",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onBurnSession) {
                        Icon(
                            imageVector = Icons.Rounded.LocalFireDepartment,
                            contentDescription = "Burn Session (Wipe RAM & Keys)",
                            tint = CoralTransmit,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Radio, contentDescription = "Radio") },
                    label = { Text("Radio") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CyanPulse,
                        selectedTextColor = CyanPulse,
                        indicatorColor = CyanPulse.copy(alpha = 0.14f),
                        unselectedIconColor = TextMuted,
                        unselectedTextColor = TextMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.peers.isNotEmpty()) {
                                    Badge(containerColor = CyanPulse, contentColor = ObsidianBg) {
                                        Text("${state.peers.size}")
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Hub, contentDescription = "Network")
                        }
                    },
                    label = { Text("Network") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CyanPulse,
                        selectedTextColor = CyanPulse,
                        indicatorColor = CyanPulse.copy(alpha = 0.14f),
                        unselectedIconColor = TextMuted,
                        unselectedTextColor = TextMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = {
                        selectedTab = 2
                        onMarkRead()
                    },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.unreadTargets.isNotEmpty()) {
                                    Badge(containerColor = CoralTransmit)
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.ChatBubble, contentDescription = "Chat")
                        }
                    },
                    label = { Text("Chat") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CyanPulse,
                        selectedTextColor = CyanPulse,
                        indicatorColor = CyanPulse.copy(alpha = 0.14f),
                        unselectedIconColor = TextMuted,
                        unselectedTextColor = TextMuted
                    )
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> RadioTab(
                    state = state,
                    onPttDown = onPttDown,
                    onPttUp = onPttUp,
                    onToggleMute = onToggleMute,
                    onTogglePttLock = onTogglePttLock,
                    onToggleRogerBeep = onToggleRogerBeep,
                    onOpenNetworkTab = { selectedTab = 1 },
                    onOpenChatTab = {
                        selectedTab = 2
                        onMarkRead()
                    }
                )
                1 -> PeersChannelsTab(
                    state = state,
                    onSelectChannel = {
                        onSelectChannel(it)
                        selectedTab = 0
                    },
                    onSelectPeer = {
                        onSelectPeer(it)
                        selectedTab = 0
                    }
                )
                2 -> ChatTab(
                    state = state,
                    onSendText = onSendText,
                    onClearChat = onClearChat
                )
            }
        }
    }
}
