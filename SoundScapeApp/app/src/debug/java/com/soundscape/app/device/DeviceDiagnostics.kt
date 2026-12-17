package com.soundscape.app.device

import android.util.Log

internal inline fun shakeDebug(message: () -> String) { Log.d("SoundScapeShake", message()) }

internal fun hapticsDebug(message: String) { Log.d("SoundScapeHaptics", message) }
