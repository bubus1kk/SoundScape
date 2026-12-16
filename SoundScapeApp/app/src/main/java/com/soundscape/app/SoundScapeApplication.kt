package com.soundscape.app

import android.app.Application
import com.soundscape.app.core.domain.repository.ProfileSession
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class SoundScapeApplication : Application() {
    @Inject lateinit var profile: ProfileSession
}
