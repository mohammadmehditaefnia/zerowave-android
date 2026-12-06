# ZeroWave (`v1.0.0`) — Encrypted Zero-Storage LAN Walkie-Talkie for Android

ZeroWave is a native Kotlin + Jetpack Compose Android walkie-talkie and ephemeral text messenger that works **strictly over your local Wi-Fi / LAN** with **no internet, no servers, and zero disk storage**.

## Key Features (v1.0.0)
- **Zero-Persistence (RAM-Only)**: No SQLite/Room database, no `SharedPreferences`, no disk cache, `allowBackup=false`, and `FLAG_SECURE` screen protection. Tap the **Burn** icon anytime to wipe RAM and rotate keys instantly.
- **End-to-End Encryption**:
  - **1-on-1 Direct Talk & Chat**: Ephemeral **ECDH (P-256)** key exchange + **AES-256-GCM** per-packet encryption with a matching verification fingerprint.
  - **Private Group Channels**: Passphrase-derived **PBKDF2-HMAC-SHA256** (65,536 iterations) + **AES-256-GCM**.
- **Walkie-Talkie PTT & Background Radio**:
  - Low-latency 16kHz PCM UDP voice streaming (`AudioRecord` + `AudioTrack` with hardware echo cancellation & noise suppression).
  - Runs as an Android **Foreground Service** with `MulticastLock` and `WakeLock` so incoming voice plays even when the app is minimized or the screen is off.
  - Hold-to-Talk or Hands-Free Tap mode, haptic feedback, and synthesized Roger Beep chirp.
- **Auto-Discovery on Same Network**: Devices on the same Wi-Fi router or hotspot find each other automatically over UDP broadcast.
- **Ephemeral Text Chat**: Real-time encrypted text alongside voice for both Group Channels and Direct 1-on-1 sessions.

## Building the APK via GitHub Actions
Push this repository to GitHub and open the **Actions** tab — `.github/workflows/build-apk.yml` automatically builds `app-debug.apk` using JDK 17 and Gradle 8.7.
