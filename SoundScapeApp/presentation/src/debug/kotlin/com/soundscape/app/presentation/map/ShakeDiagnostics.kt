package com.soundscape.app.presentation.map

import android.util.Log

internal inline fun shakeDebug(message: () -> String) {
    // The local JVM has no Android log implementation.
    runCatching { Log.d("SoundScapeShake", message()) }
}
