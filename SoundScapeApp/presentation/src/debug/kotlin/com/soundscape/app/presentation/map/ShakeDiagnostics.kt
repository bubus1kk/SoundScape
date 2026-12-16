package com.soundscape.app.presentation.map

import android.util.Log

internal inline fun shakeDebug(message: () -> String) {
    runCatching { Log.d("SoundScapeShake", message()) }
}
