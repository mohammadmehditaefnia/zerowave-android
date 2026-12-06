package com.zerowave.ptt.state

import com.zerowave.ptt.crypto.CryptoEngine
import com.zerowave.ptt.model.ChannelRoom
import com.zerowave.ptt.model.EphemeralMessage
import com.zerowave.ptt.model.PeerInfo
import com.zerowave.ptt.model.RadioState
import com.zerowave.ptt.model.SessionUiState
import com.zerowave.ptt.model.TalkTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Pure in-memory session state. Nothing is persisted to disk.
 */
object SessionStateHolder {
    val crypto = CryptoEngine()

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    private const val MAX_MESSAGES_PER_TARGET = 100

    fun completeSetup(callsign: String) {
        val clean = callsign.trim().ifBlank { "Unit-${(10..99).random()}" }.take(20)
        _uiState.update { state ->
            state.copy(
                callsign = clean,
                isSetupComplete = true,
                safetyFingerprint = computeFingerprintFor(state.activeTarget)
            )
        }
    }

    fun updateServiceRunning(running: Boolean) {
        _uiState.update { it.copy(isServiceRunning = running) }
    }

    fun updateLocalIp(ip: String) {
        _uiState.update { it.copy(localIp = ip) }
    }

    fun toggleMute() {
        _uiState.update { it.copy(isMuted = !it.isMuted) }
    }

    fun toggleRogerBeep() {
        _uiState.update { it.copy(rogerBeepEnabled = !it.rogerBeepEnabled) }
    }

    fun togglePttLock() {
        _uiState.update { it.copy(pttLockEnabled = !it.pttLockEnabled) }
    }

    fun setRadioState(radioState: RadioState, speakerName: String? = null, level: Float = 0f) {
        _uiState.update {
            it.copy(
                radioState = radioState,
                activeSpeakerName = speakerName,
                audioLevel = level
            )
        }
    }

    fun updateAudioLevel(level: Float) {
        _uiState.update { it.copy(audioLevel = level) }
    }

    fun selectGroupChannel(room: ChannelRoom) {
        val target = TalkTarget.Group(room)
        _uiState.update { state ->
            val exists = state.channels.any { it.name.equals(room.name, ignoreCase = true) }
            val updatedChannels = if (exists) {
                state.channels.map {
                    if (it.name.equals(room.name, ignoreCase = true)) room else it
                }
            } else {
                state.channels + room
            }
            state.copy(
                channels = updatedChannels,
                activeTarget = target,
                unreadTargets = state.unreadTargets - target.targetKey,
                safetyFingerprint = computeFingerprintFor(target)
            )
        }
    }

    fun selectDirectPeer(peer: PeerInfo) {
        val target = TalkTarget.Direct(peer)
        _uiState.update { state ->
            state.copy(
                activeTarget = target,
                unreadTargets = state.unreadTargets - target.targetKey,
                safetyFingerprint = computeFingerprintFor(target)
            )
        }
    }

    fun markActiveTargetRead() {
        _uiState.update { state ->
            state.copy(unreadTargets = state.unreadTargets - state.activeTarget.targetKey)
        }
    }

    fun upsertPeer(peer: PeerInfo) {
        _uiState.update { state ->
            val list = state.peers.filterNot { it.nodeId == peer.nodeId } + peer
            val sorted = list.sortedBy { it.callsign.lowercase() }
            val updatedTarget = when (val t = state.activeTarget) {
                is TalkTarget.Direct -> {
                    if (t.peer.nodeId == peer.nodeId) TalkTarget.Direct(peer) else t
                }
                else -> t
            }
            state.copy(
                peers = sorted,
                activeTarget = updatedTarget,
                safetyFingerprint = computeFingerprintFor(updatedTarget)
            )
        }
    }

    fun pruneStalePeers(nowMs: Long, timeoutMs: Long = 9000L) {
        _uiState.update { state ->
            val fresh = state.peers.filter { nowMs - it.lastSeenMs <= timeoutMs }
            if (fresh.size == state.peers.size) state else state.copy(peers = fresh)
        }
    }

    fun addMessage(msg: EphemeralMessage, markUnreadIfInactive: Boolean = true) {
        _uiState.update { state ->
            val currentList = state.messagesByTarget[msg.targetKey].orEmpty()
            val updatedList = (currentList + msg).takeLast(MAX_MESSAGES_PER_TARGET)
            val updatedMap = state.messagesByTarget.toMutableMap().apply {
                put(msg.targetKey, updatedList)
            }
            val updatedUnread = if (markUnreadIfInactive && state.activeTarget.targetKey != msg.targetKey) {
                state.unreadTargets + msg.targetKey
            } else {
                state.unreadTargets
            }
            state.copy(
                messagesByTarget = updatedMap,
                unreadTargets = updatedUnread
            )
        }
    }

    fun clearActiveChat() {
        _uiState.update { state ->
            val updatedMap = state.messagesByTarget.toMutableMap().apply {
                remove(state.activeTarget.targetKey)
            }
            state.copy(messagesByTarget = updatedMap)
        }
    }

    /**
     * Panic Wipe ("Burn Session"): zeroes all keys in RAM, clears all messages & peers,
     * and rotates the ephemeral node ID.
     */
    fun burnSession() {
        crypto.wipeAndRotate()
        val defaultRoom = ChannelRoom("Lobby", "", isPreset = true)
        val defaultTarget = TalkTarget.Group(defaultRoom)
        _uiState.update { state ->
            state.copy(
                localNodeId = UUID.randomUUID().toString().take(12),
                radioState = RadioState.IDLE,
                audioLevel = 0f,
                activeSpeakerName = null,
                pttLockEnabled = false,
                activeTarget = defaultTarget,
                peers = emptyList(),
                messagesByTarget = emptyMap(),
                unreadTargets = emptySet(),
                safetyFingerprint = computeFingerprintFor(defaultTarget)
            )
        }
    }

    private fun computeFingerprintFor(target: TalkTarget): String {
        return when (target) {
            is TalkTarget.Group -> crypto.computeChannelFingerprint(target.room.name, target.room.passphrase)
            is TalkTarget.Direct -> crypto.computeDirectFingerprint(target.peer.publicKeyBase64)
        }
    }
}
