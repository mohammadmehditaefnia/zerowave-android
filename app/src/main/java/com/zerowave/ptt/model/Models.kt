package com.zerowave.ptt.model

import java.util.UUID

data class PeerInfo(
    val nodeId: String,
    val callsign: String,
    val ipAddress: String,
    val publicKeyBase64: String,
    val activeChannel: String,
    val isTransmitting: Boolean = false,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class ChannelRoom(
    val name: String,
    val passphrase: String = "",
    val isPreset: Boolean = false
) {
    val isPassphraseProtected: Boolean
        get() = passphrase.isNotBlank()
}

sealed class TalkTarget {
    abstract val displayTitle: String
    abstract val targetKey: String

    data class Group(val room: ChannelRoom) : TalkTarget() {
        override val displayTitle: String = "#${room.name}"
        override val targetKey: String = "group:${room.name.lowercase()}"
    }

    data class Direct(val peer: PeerInfo) : TalkTarget() {
        override val displayTitle: String = peer.callsign
        override val targetKey: String = "direct:${peer.nodeId}"
    }
}

data class EphemeralMessage(
    val id: String = UUID.randomUUID().toString(),
    val targetKey: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isSelf: Boolean = false,
    val isEncrypted: Boolean = true
)

enum class RadioState {
    IDLE,
    TRANSMITTING,
    RECEIVING
}

data class SessionUiState(
    val callsign: String = "Unit-${(10..99).random()}",
    val localNodeId: String = UUID.randomUUID().toString().take(12),
    val localIp: String = "Detecting...",
    val isServiceRunning: Boolean = false,
    val isSetupComplete: Boolean = false,
    val isMuted: Boolean = false,
    val rogerBeepEnabled: Boolean = true,
    val pttLockEnabled: Boolean = false,
    val radioState: RadioState = RadioState.IDLE,
    val audioLevel: Float = 0f,
    val activeSpeakerName: String? = null,
    val activeTarget: TalkTarget = TalkTarget.Group(ChannelRoom("Lobby", "", isPreset = true)),
    val channels: List<ChannelRoom> = listOf(
        ChannelRoom("Lobby", "", isPreset = true),
        ChannelRoom("Alpha", "", isPreset = true),
        ChannelRoom("Ops", "", isPreset = true)
    ),
    val peers: List<PeerInfo> = emptyList(),
    val messagesByTarget: Map<String, List<EphemeralMessage>> = emptyMap(),
    val unreadTargets: Set<String> = emptySet(),
    val safetyFingerprint: String = "----"
)
