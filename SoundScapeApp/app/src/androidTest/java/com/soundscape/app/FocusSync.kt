package com.soundscape.app

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage

internal fun ComposeTestRule.awaitActivityFocus() {
    waitForIdle()
    waitUntil(timeoutMillis = 5_000) {
        runOnUiThread {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .any { !it.isFinishing && it.hasWindowFocus() }
        }
    }
}
