package com.zerowave.ptt

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zerowave.ptt.service.WalkieService
import com.zerowave.ptt.state.SessionStateHolder
import com.zerowave.ptt.ui.screens.MainScreen
import com.zerowave.ptt.ui.theme.ZeroWaveTheme

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            WalkieService.startService(this)
        } else {
            Toast.makeText(
                this,
                "Microphone permission is required for walkie-talkie voice.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Prevent screenshots & app-switcher thumbnails from leaking ephemeral chats
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        setContent {
            ZeroWaveTheme {
                val state by SessionStateHolder.uiState.collectAsStateWithLifecycle()

                MainScreen(
                    state = state,
                    onCompleteSetup = { callsign ->
                        SessionStateHolder.completeSetup(callsign)
                        ensurePermissionsAndStart()
                    },
                    onPttDown = {
                        if (hasMicPermission()) {
                            WalkieService.sendCommand(this, WalkieService.ACTION_PTT_DOWN)
                        } else {
                            ensurePermissionsAndStart()
                        }
                    },
                    onPttUp = {
                        WalkieService.sendCommand(this, WalkieService.ACTION_PTT_UP)
                    },
                    onToggleMute = {
                        WalkieService.sendCommand(this, WalkieService.ACTION_TOGGLE_MUTE)
                    },
                    onTogglePttLock = {
                        SessionStateHolder.togglePttLock()
                    },
                    onToggleRogerBeep = {
                        SessionStateHolder.toggleRogerBeep()
                    },
                    onSelectChannel = { room ->
                        SessionStateHolder.selectGroupChannel(room)
                    },
                    onSelectPeer = { peer ->
                        SessionStateHolder.selectDirectPeer(peer)
                    },
                    onSendText = { text ->
                        WalkieService.sendCommand(this, WalkieService.ACTION_SEND_TEXT, text)
                    },
                    onClearChat = {
                        SessionStateHolder.clearActiveChat()
                    },
                    onMarkRead = {
                        SessionStateHolder.markActiveTargetRead()
                    },
                    onBurnSession = {
                        WalkieService.sendCommand(this, WalkieService.ACTION_STOP_AND_BURN)
                        Toast.makeText(
                            this,
                            "Session burned — RAM wiped & keys rotated.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensurePermissionsAndStart() {
        val needed = mutableListOf<String>()
        if (!hasMicPermission()) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (needed.isEmpty()) {
            WalkieService.startService(this)
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }
}
