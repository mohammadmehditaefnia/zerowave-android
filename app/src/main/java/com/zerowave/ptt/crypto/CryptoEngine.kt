package com.zerowave.ptt.crypto

import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Arrays
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * RAM-only Cryptography Engine:
 * - Ephemeral ECDH (secp256r1) for 1-on-1 peer key agreement
 * - PBKDF2-HMAC-SHA256 for passphrase-locked group channels
 * - AES-256-GCM with fresh 96-bit random IV per voice frame & text message
 */
class CryptoEngine {
    companion object {
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
        private const val PBKDF2_ITERATIONS = 65536
        private const val KEY_LENGTH_BITS = 256
    }

    private val secureRandom = SecureRandom()
    private var localKeyPair: KeyPair = generateEphemeralKeyPair()

    private val peerKeyCache = ConcurrentHashMap<String, ByteArray>()
    private val channelKeyCache = ConcurrentHashMap<String, ByteArray>()

    @Synchronized
    fun getPublicKeyBase64(): String {
        return Base64.encodeToString(localKeyPair.public.encoded, Base64.NO_WRAP)
    }

    private fun generateEphemeralKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        return kpg.generateKeyPair()
    }

    fun getOrDerivePeerKey(peerPublicKeyBase64: String): ByteArray? {
        peerKeyCache[peerPublicKeyBase64]?.let { return it }
        return try {
            val remoteBytes = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
            val kf = KeyFactory.getInstance("EC")
            val remotePubKey = kf.generatePublic(X509EncodedKeySpec(remoteBytes))

            val ka = KeyAgreement.getInstance("ECDH")
            ka.init(localKeyPair.private)
            ka.doPhase(remotePubKey, true)
            val sharedSecret = ka.generateSecret()

            // KDF: SHA-256 over shared secret + domain separator
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("ZeroWave-ECDH-v1".toByteArray(Charsets.UTF_8))
            val aesKey = digest.digest(sharedSecret)
            Arrays.fill(sharedSecret, 0.toByte())

            peerKeyCache[peerPublicKeyBase64] = aesKey
            aesKey
        } catch (_: Exception) {
            null
        }
    }

    fun getOrDeriveChannelKey(channelName: String, passphrase: String): ByteArray {
        val cacheId = "${channelName.lowercase()}::$passphrase"
        channelKeyCache[cacheId]?.let { return it }

        val effectiveSecret = if (passphrase.isBlank()) {
            "ZW_OPEN_LAN_CHANNEL_${channelName.lowercase()}"
        } else {
            passphrase
        }
        val salt = "ZeroWave-Channel-v1:${channelName.lowercase()}".toByteArray(Charsets.UTF_8)
        val spec = PBEKeySpec(effectiveSecret.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derived = factory.generateSecret(spec).encoded
        spec.clearPassword()

        channelKeyCache[cacheId] = derived
        return derived
    }

    fun encrypt(key: ByteArray, plaintext: ByteArray): ByteArray {
        val iv = ByteArray(GCM_IV_LENGTH)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)

        val out = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, out, 0, iv.size)
        System.arraycopy(ciphertext, 0, out, iv.size, ciphertext.size)
        return out
    }

    fun decrypt(key: ByteArray, packet: ByteArray): ByteArray? {
        if (packet.size <= GCM_IV_LENGTH + 16) return null
        return try {
            val iv = packet.copyOfRange(0, GCM_IV_LENGTH)
            val ciphertext = packet.copyOfRange(GCM_IV_LENGTH, packet.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            null
        }
    }

    fun computeDirectFingerprint(peerPublicKeyBase64: String): String {
        val mine = getPublicKeyBase64()
        val combined = if (mine <= peerPublicKeyBase64) "$mine|$peerPublicKeyBase64" else "$peerPublicKeyBase64|$mine"
        val hash = MessageDigest.getInstance("SHA-256").digest(combined.toByteArray(Charsets.UTF_8))
        val hex = hash.take(3).joinToString("") { "%02X".format(it) }
        return "${hex.substring(0, 3)}-${hex.substring(3, 6)}"
    }

    fun computeChannelFingerprint(channelName: String, passphrase: String): String {
        if (passphrase.isBlank()) return "OPEN-LAN"
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("${channelName.lowercase()}:$passphrase".toByteArray(Charsets.UTF_8))
        val hex = hash.take(3).joinToString("") { "%02X".format(it) }
        return "KEY-${hex.substring(0, 4)}"
    }

    fun shortTargetHash(value: String): ByteArray {
        return MessageDigest.getInstance("SHA-256")
            .digest(value.lowercase().toByteArray(Charsets.UTF_8))
            .copyOfRange(0, 8)
    }

    @Synchronized
    fun wipeAndRotate() {
        peerKeyCache.values.forEach { Arrays.fill(it, 0.toByte()) }
        peerKeyCache.clear()
        channelKeyCache.values.forEach { Arrays.fill(it, 0.toByte()) }
        channelKeyCache.clear()
        localKeyPair = generateEphemeralKeyPair()
    }
}
