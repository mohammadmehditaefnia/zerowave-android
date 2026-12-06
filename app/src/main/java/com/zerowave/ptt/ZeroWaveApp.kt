package com.zerowave.ptt

import android.app.Application

/**
 * Strict Zero-Persistence Application class.
 * No databases, no SharedPreferences, no disk caches are ever initialized.
 */
class ZeroWaveApp : Application()
