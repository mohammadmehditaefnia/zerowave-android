package com.zerowave.ptt.network

import android.util.Base64
import com.zerowave.ptt.AppVersion
import com.zerowave.ptt.audio.AudioEngine
import com.zerowave.ptt.model.EphemeralMessage
import com.zerowave.ptt.model.PeerInfo
import com.zerowave.ptt.model.RadioState
import com.zerowave.ptt.model.TalkTarget
import com.zerowave.ptt.state.SessionStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

/**
 * Zero-configuration LAN Peer Discovery, Encrypted UDP Voice Streaming,
 * and Encrypted TCP Ephemeral Text Messaging.
 */
class LanMeshEngine(
    private val scope: CoroutineScope,
    private val audioEngine: AudioEngine
) {
    companion object {
        const val DISCOVERY_PORT = 45454
        const val VOICE_PORT = 45455
        const val CHAT_PORT = 45456

        private const val MAGIC_0: Byte = 0x5A // 'Z'
        private const val MAGIC_1: Byte = 0x57 // 'W'
        private const val MODE_GROUP: Byte = 0
        private const val MODE_DIRECT: Byte = 1
    }

    private var discoveryRxJob: Job? = null
    private var discoveryTxJob: Job? = null
    private var voiceRxJob: Job? = null
    private var chatRxJob: Job? = null
    private var rxTimeoutJob: Job? = null

    private var discoverySocket: DatagramSocket? = null
    private var voiceRxSocket: DatagramSocket? = null
    private var voiceTxSocket: DatagramSocket? = null
    private var chatServerSocket: ServerSocket? = null

    private val sequenceCounter = AtomicInteger(0)
    @Volatile
    private var lastRxTimestampMs: Long = 0L

    fun start() {
        stop()
        SessionStateHolder.updateLocalIp(detectLocalIpv4())

        startDiscoveryListener()
        startDiscoveryBroadcaster()
        startVoiceListener()
        startChatServer()
        startRxSilenceWatcher()
    }

    fun stop() {
        discoveryRxJob?.cancel()
        discoveryTxJob?.cancel()
        voiceRxJob?.cancel()
        chatRxJob?.cancel()
        rxTimeoutJob?.cancel()

        runCatching { discoverySocket?.close() }
        runCatching { voiceRxSocket?.close() }
        runCatching { voiceTxSocket?.close() }
        runCatching { chatServerSocket?.close() }

        discoverySocket = null
        voiceRxSocket = null
        voiceTxSocket = null
        chatServerSocket = null
    }

    // -------------------------------------------------------------------------
    // 1. LAN Peer Discovery (UDP Broadcast)
    // -------------------------------------------------------------------------
    private fun startDiscoveryListener() {
        discoveryRxJob = scope.launch(Dispatchers.IO) {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
                discoverySocket = sock
                val buf = ByteArray(2048)

                while (isActive) {
                    val packet = DatagramPacket(buf, buf.size)
                    sock.receive(packet)
                    val jsonStr = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val senderIp = packet.address?.hostAddress ?: continue
                    handleDiscoveryBeacon(jsonStr, senderIp)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startDiscoveryBroadcaster() {
        discoveryTxJob = scope.launch(Dispatchers.IO) {
            val txSock = DatagramSocket().apply { broadcast = true }
            try {
                while (isActive) {
                    val state = SessionStateHolder.uiState.value
                    SessionStateHolder.updateLocalIp(detectLocalIpv4())
                    SessionStateHolder.pruneStalePeers(System.currentTimeMillis())

                    val activeCh = when (val t = state.activeTarget) {
                        is TalkTarget.Group -> t.room.name
                        is TalkTarget.Direct -> "Direct"
                    }

                    val beacon = JSONObject().apply {
                        put("v", AppVersion.PROTOCOL_VERSION)
                        put("id", state.localNodeId)
                        put("name", state.callsign)
                        put("pub", SessionStateHolder.crypto.getPublicKeyBase64())
                        put("ch", activeCh)
                        put("tx", state.radioState == RadioState.TRANSMITTING)
                    }.toString().toByteArray(Charsets.UTF_8)

                    for (bcast in getBroadcastAddresses()) {
                        runCatching {
                            txSock.send(DatagramPacket(beacon, beacon.size, bcast, DISCOVERY_PORT))
                        }
                    }
                    delay(2000L)
                }
            } finally {
                runCatching { txSock.close() }
            }
        }
    }

    private fun handleDiscoveryBeacon(jsonStr: String, senderIp: String) {
        runCatching {
            val obj = JSONObject(jsonStr)
            val nodeId = obj.optString("id")
            if (nodeId.isBlank() || nodeId == SessionStateHolder.uiState.value.localNodeId) return
            val name = obj.optString("name", "Unknown")
            val pub = obj.optString("pub")
            if (pub.isBlank()) return
            val ch = obj.optString("ch", "Lobby")
            val isTx = obj.optBoolean("tx", false)

            SessionStateHolder.upsertPeer(
                PeerInfo(
                    nodeId = nodeId,
                    callsign = name,
                    ipAddress = senderIp,
                    publicKeyBase64 = pub,
                    activeChannel = ch,
                    isTransmitting = isTx,
                    lastSeenMs = System.currentTimeMillis()
                )
            )
        }
    }

    // -------------------------------------------------------------------------
    // 2. Encrypted UDP Walkie-Talkie Voice Streaming
    // -------------------------------------------------------------------------
    fun sendVoiceFrame(pcmBytes: ByteArray) {
        val state = SessionStateHolder.uiState.value
        val senderIdBytes = state.localNodeId.toByteArray(Charsets.UTF_8)
        if (senderIdBytes.size > 64) return

        val mode: Byte
        val targetHash: ByteArray
        val key: ByteArray
        val destinations: List<InetAddress>

        when (val target = state.activeTarget) {
            is TalkTarget.Group -> {
                mode = MODE_GROUP
                targetHash = SessionStateHolder.crypto.shortTargetHash(target.room.name)
                key = SessionStateHolder.crypto.getOrDeriveChannelKey(target.room.name, target.room.passphrase)
                destinations = getBroadcastAddresses()
            }
            is TalkTarget.Direct -> {
                mode = MODE_DIRECT
                targetHash = SessionStateHolder.crypto.shortTargetHash(target.peer.nodeId)
                key = SessionStateHolder.crypto.getOrDerivePeerKey(target.peer.publicKeyBase64) ?: return
                destinations = listOfNotNull(runCatching { InetAddress.getByName(target.peer.ipAddress) }.getOrNull())
            }
        }

        val encrypted = SessionStateHolder.crypto.encrypt(key, pcmBytes)
        val seq = sequenceCounter.incrementAndGet()

        val headerLen = 2 + 1 + 8 + 1 + senderIdBytes.size + 4
        val packetBytes = ByteBuffer.allocate(headerLen + encrypted.size).apply {
            put(MAGIC_0)
            put(MAGIC_1)
            put(mode)
            put(targetHash)
            put(senderIdBytes.size.toByte())
            put(senderIdBytes)
            putInt(seq)
            put(encrypted)
        }.array()

        val sock = voiceTxSocket ?: DatagramSocket().apply { broadcast = true }.also { voiceTxSocket = it }
        for (dest in destinations) {
            runCatching {
                sock.send(DatagramPacket(packetBytes, packetBytes.size, dest, VOICE_PORT))
            }
        }
    }

    private fun startVoiceListener() {
        voiceRxJob = scope.launch(Dispatchers.IO) {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(VOICE_PORT))
                }
                voiceRxSocket = sock
                val buf = ByteArray(2048)

                while (isActive) {
                    val packet = DatagramPacket(buf, buf.size)
                    sock.receive(packet)
                    handleIncomingVoicePacket(packet.data, packet.length)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun handleIncomingVoicePacket(data: ByteArray, length: Int) {
        if (length < 20) return
        if (data[0] != MAGIC_0 || data[1] != MAGIC_1) return

        val state = SessionStateHolder.uiState.value
        // Half-duplex walkie-talkie: ignore incoming audio while transmitting
        if (state.radioState == RadioState.TRANSMITTING) return

        val mode = data[2]
        val targetHash = data.copyOfRange(3, 11)
        val senderIdLen = data[11].toInt() and 0xFF
        val headerEnd = 12 + senderIdLen + 4
        if (length <= headerEnd) return

        val senderId = String(data, 12, senderIdLen, Charsets.UTF_8)
        if (senderId == state.localNodeId) return

        val encryptedPayload = data.copyOfRange(headerEnd, length)
        val senderPeer = state.peers.firstOrNull { it.nodeId == senderId }

        val decryptKey: ByteArray? = when (mode) {
            MODE_DIRECT -> {
                val myHash = SessionStateHolder.crypto.shortTargetHash(state.localNodeId)
                if (!targetHash.contentEquals(myHash)) return
                senderPeer?.let { SessionStateHolder.crypto.getOrDerivePeerKey(it.publicKeyBase64) }
            }
            MODE_GROUP -> {
                val activeGroup = state.activeTarget as? TalkTarget.Group ?: return
                val activeHash = SessionStateHolder.crypto.shortTargetHash(activeGroup.room.name)
                if (!targetHash.contentEquals(activeHash)) return
                SessionStateHolder.crypto.getOrDeriveChannelKey(activeGroup.room.name, activeGroup.room.passphrase)
            }
            else -> null
        }

        if (decryptKey == null) return
        val pcm = SessionStateHolder.crypto.decrypt(decryptKey, encryptedPayload) ?: return

        val rms = audioEngine.playPcmFrame(pcm)
        lastRxTimestampMs = System.currentTimeMillis()
        SessionStateHolder.setRadioState(
            radioState = RadioState.RECEIVING,
            speakerName = senderPeer?.callsign ?: "Peer",
            level = rms
        )
    }

    private fun startRxSilenceWatcher() {
        rxTimeoutJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(180L)
                val state = SessionStateHolder.uiState.value
                if (state.radioState == RadioState.RECEIVING &&
                    System.currentTimeMillis() - lastRxTimestampMs > 380L
                ) {
                    SessionStateHolder.setRadioState(RadioState.IDLE, null, 0f)
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 3. Encrypted Ephemeral Text Chat (TCP)
    // -------------------------------------------------------------------------
    fun sendTextMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        val state = SessionStateHolder.uiState.value
        val target = state.activeTarget

        // Record locally in RAM immediately
        SessionStateHolder.addMessage(
            EphemeralMessage(
                targetKey = target.targetKey,
                senderId = state.localNodeId,
                senderName = state.callsign,
                text = clean,
                isSelf = true,
                isEncrypted = true
            ),
            markUnreadIfInactive = false
        )

        scope.launch(Dispatchers.IO) {
            when (target) {
                is TalkTarget.Direct -> {
                    val key = SessionStateHolder.crypto.getOrDerivePeerKey(target.peer.publicKeyBase64) ?: return@launch
                    val ct = Base64.encodeToString(
                        SessionStateHolder.crypto.encrypt(key, clean.toByteArray(Charsets.UTF_8)),
                        Base64.NO_WRAP
                    )
                    val payload = JSONObject().apply {
                        put("mode", "DIRECT")
                        put("target", target.peer.nodeId)
                        put("senderId", state.localNodeId)
                        put("senderName", state.callsign)
                        put("ct", ct)
                    }.toString()
                    sendTcpLine(target.peer.ipAddress, payload)
                }
                is TalkTarget.Group -> {
                    val key = SessionStateHolder.crypto.getOrDeriveChannelKey(target.room.name, target.room.passphrase)
                    val ct = Base64.encodeToString(
                        SessionStateHolder.crypto.encrypt(key, clean.toByteArray(Charsets.UTF_8)),
                        Base64.NO_WRAP
                    )
                    val payload = JSONObject().apply {
                        put("mode", "GROUP")
                        put("target", target.room.name)
                        put("senderId", state.localNodeId)
                        put("senderName", state.callsign)
                        put("ct", ct)
                    }.toString()

                    // Deliver to all discovered peers on LAN (only matching channel+passphrase can decrypt)
                    for (peer in state.peers) {
                        launch { sendTcpLine(peer.ipAddress, payload) }
                    }
                }
            }
        }
    }

    private fun sendTcpLine(ip: String, line: String) {
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, CHAT_PORT), 1800)
                socket.soTimeout = 1800
                OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8).use { writer ->
                    writer.write(line)
                    writer.write("\n")
                    writer.flush()
                }
            }
        }
    }

    private fun startChatServer() {
        chatRxJob = scope.launch(Dispatchers.IO) {
            try {
                val server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(CHAT_PORT))
                }
                chatServerSocket = server

                while (isActive) {
                    val client = server.accept()
                    launch {
                        runCatching {
                            client.use { s ->
                                s.soTimeout = 2000
                                val line = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8)).readLine()
                                if (!line.isNullOrBlank()) {
                                    handleIncomingChatJson(line)
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun handleIncomingChatJson(line: String) {
        runCatching {
            val obj = JSONObject(line)
            val mode = obj.optString("mode")
            val targetName = obj.optString("target")
            val senderId = obj.optString("senderId")
            val senderName = obj.optString("senderName", "Peer")
            val ctBase64 = obj.optString("ct")

            val state = SessionStateHolder.uiState.value
            if (senderId == state.localNodeId || ctBase64.isBlank()) return
            val ctBytes = Base64.decode(ctBase64, Base64.NO_WRAP)

            when (mode) {
                "DIRECT" -> {
                    if (targetName != state.localNodeId) return
                    val peer = state.peers.firstOrNull { it.nodeId == senderId } ?: return
                    val key = SessionStateHolder.crypto.getOrDerivePeerKey(peer.publicKeyBase64) ?: return
                    val plain = SessionStateHolder.crypto.decrypt(key, ctBytes) ?: return
                    SessionStateHolder.addMessage(
                        EphemeralMessage(
                            targetKey = "direct:$senderId",
                            senderId = senderId,
                            senderName = senderName,
                            text = String(plain, Charsets.UTF_8),
                            isSelf = false,
                            isEncrypted = true
                        )
                    )
                }
                "GROUP" -> {
                    val matchingRoom = state.channels.firstOrNull {
                        it.name.equals(targetName, ignoreCase = true)
                    } ?: return
                    val key = SessionStateHolder.crypto.getOrDeriveChannelKey(matchingRoom.name, matchingRoom.passphrase)
                    val plain = SessionStateHolder.crypto.decrypt(key, ctBytes) ?: return
                    SessionStateHolder.addMessage(
                        EphemeralMessage(
                            targetKey = "group:${matchingRoom.name.lowercase()}",
                            senderId = senderId,
                            senderName = senderName,
                            text = String(plain, Charsets.UTF_8),
                            isSelf = false,
                            isEncrypted = true
                        )
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Network Interface Helpers
    // -------------------------------------------------------------------------
    private fun getBroadcastAddresses(): List<InetAddress> {
        val result = LinkedHashSet<InetAddress>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.interfaceAddresses) {
                    addr.broadcast?.let { result.add(it) }
                }
            }
        }
        runCatching { result.add(InetAddress.getByName("255.255.255.255")) }
        return result.toList()
    }

    private fun detectLocalIpv4(): String {
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress ?: "LAN"
                    }
                }
            }
        }
        return "Offline / No Wi-Fi"
    }
}
