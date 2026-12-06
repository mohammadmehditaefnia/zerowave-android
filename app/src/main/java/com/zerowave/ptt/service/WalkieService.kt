package com.zerowave.ptt.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.zerowave.ptt.MainActivity
import com.zerowave.ptt.audio.AudioEngine
import com.zerowave.ptt.model.RadioState
import com.zerowave.ptt.network.LanMeshEngine
import com.zerowave.ptt.state.SessionStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground Service keeping the walkie-talkie radio alive in the background
 * even when the screen is locked or the user switches apps.
 */
class WalkieService : Service() {

    companion object {
        const val CHANNEL_ID = "zerowave_radio_channel"
        const val NOTIFICATION_ID = 4545

        const val ACTION_START = "com.zerowave.ptt.ACTION_START"
        const val ACTION_STOP_AND_BURN = "com.zerowave.ptt.ACTION_STOP_AND_BURN"
        const val ACTION_TOGGLE_MUTE = "com.zerowave.ptt.ACTION_TOGGLE_MUTE"
        const val ACTION_PTT_DOWN = "com.zerowave.ptt.ACTION_PTT_DOWN"
        const val ACTION_PTT_UP = "com.zerowave.ptt.ACTION_PTT_UP"
        const val ACTION_SEND_TEXT = "com.zerowave.ptt.ACTION_SEND_TEXT"
        const val EXTRA_TEXT = "extra_text"

        fun startService(context: Context) {
            val intent = Intent(context, WalkieService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendCommand(context: Context, action: String, text: String? = null) {
            val intent = Intent(context, WalkieService::class.java).setAction(action)
            if (text != null) intent.putExtra(EXTRA_TEXT, text)
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var audioEngine: AudioEngine
    private lateinit var meshEngine: LanMeshEngine

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var isStarted = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        audioEngine = AudioEngine(serviceScope)
        meshEngine = LanMeshEngine(serviceScope, audioEngine)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> ensureStarted()
            ACTION_PTT_DOWN -> {
                ensureStarted()
                beginTransmit()
            }
            ACTION_PTT_UP -> endTransmit()
            ACTION_TOGGLE_MUTE -> {
                SessionStateHolder.toggleMute()
                audioEngine.isMuted = SessionStateHolder.uiState.value.isMuted
                updateNotification()
            }
            ACTION_SEND_TEXT -> {
                ensureStarted()
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                meshEngine.sendTextMessage(text)
            }
            ACTION_STOP_AND_BURN -> {
                endTransmit()
                SessionStateHolder.burnSession()
                SessionStateHolder.updateServiceRunning(false)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun ensureStarted() {
        if (isStarted) return
        isStarted = true

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        acquireLocks()
        meshEngine.start()
        SessionStateHolder.updateServiceRunning(true)

        serviceScope.launch {
            SessionStateHolder.uiState.collectLatest { state ->
                audioEngine.isMuted = state.isMuted
                updateNotification()
            }
        }
    }

    private fun beginTransmit() {
        val state = SessionStateHolder.uiState.value
        if (state.radioState == RadioState.TRANSMITTING) return

        if (state.rogerBeepEnabled) {
            audioEngine.playRogerBeep(isStart = true)
        }
        SessionStateHolder.setRadioState(RadioState.TRANSMITTING, state.callsign, 0.1f)
        audioEngine.startTransmit { pcm, rms ->
            SessionStateHolder.updateAudioLevel(rms)
            meshEngine.sendVoiceFrame(pcm)
        }
    }

    private fun endTransmit() {
        val state = SessionStateHolder.uiState.value
        if (state.radioState != RadioState.TRANSMITTING) return

        audioEngine.stopTransmit()
        if (state.rogerBeepEnabled) {
            audioEngine.playRogerBeep(isStart = false)
        }
        SessionStateHolder.setRadioState(RadioState.IDLE, null, 0f)
    }

    private fun acquireLocks() {
        runCatching {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("ZeroWaveMulticastLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZeroWave::RadioWakeLock").apply {
                setReferenceCounted(false)
                acquire(60 * 60 * 1000L) // 1 hour renewable safety window
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ZeroWave Radio Standby",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps encrypted LAN walkie-talkie active in the background"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val state = SessionStateHolder.uiState.value
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val muteIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WalkieService::class.java).setAction(ACTION_TOGGLE_MUTE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val burnIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, WalkieService::class.java).setAction(ACTION_STOP_AND_BURN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val statusLine = when (state.radioState) {
            RadioState.TRANSMITTING -> "TX • Transmitting to ${state.activeTarget.displayTitle}"
            RadioState.RECEIVING -> "RX • ${state.activeSpeakerName ?: "Peer"} is talking"
            RadioState.IDLE -> "${state.activeTarget.displayTitle} • ${state.peers.size} online • RAM-Only"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ZeroWave Radio ${if (state.isMuted) "(Muted)" else "Active"}")
            .setContentText(statusLine)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(0, if (state.isMuted) "Unmute" else "Mute", muteIntent)
            .addAction(0, "Burn & Exit", burnIntent)
            .build()
    }

    private fun updateNotification() {
        if (!isStarted) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        isStarted = false
        meshEngine.stop()
        audioEngine.release()
        releaseLocks()
        SessionStateHolder.updateServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
