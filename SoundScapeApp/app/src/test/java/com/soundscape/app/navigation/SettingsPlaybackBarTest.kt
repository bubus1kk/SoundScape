package com.soundscape.app.navigation

import com.soundscape.app.presentation.settings.SettingsPage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPlaybackBarTest {
    @Test fun settingsHidePlayerAndLeavingSettingsRestoresIt() {
        assertTrue(allowsPlaybackBar(ProfileNavigation.Own))
        SettingsPage.entries.forEach { assertFalse(it.route, allowsPlaybackBar(it.route)) }
        assertTrue(allowsPlaybackBar(LISTENING_HISTORY_ROUTE))
        assertTrue(allowsPlaybackBar(AppDestination.Library.route))
    }
}
