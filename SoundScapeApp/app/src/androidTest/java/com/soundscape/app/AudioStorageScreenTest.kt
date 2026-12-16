package com.soundscape.app

import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.AudioCacheLimit
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.playback.PlaybackAudioCache
import com.soundscape.app.playback.PlaybackResources
import com.soundscape.app.presentation.R as PresentationR
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.text.NumberFormat
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class AudioStorageScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    @OptIn(UnstableApi::class)
    fun limitPersistsAndClearRemovesAuthorizedFixture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ss30Screenshots") == "true")
        val cache = EntryPointAccessors.fromApplication(context, PlaybackResources::class.java).audioCache()
        assertEquals("Use an emulator with an empty audio cache", 0L, runBlocking { cache.bytes() })
        val originalLimit = runBlocking { cache.limits.first() }
        val file = File.createTempFile("ss30-audio-", ".wav", context.cacheDir)
        val audio = PlaybackSource.InApp(UUID.randomUUID(), file.toURI(), cacheAllowed = true, provider = "fixture")
        try {
            writePcmFixture(file)
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithContentDescription(context.getString(PresentationR.string.home_profile)).performClick()
                compose.onNodeWithContentDescription(context.getString(PresentationR.string.profile_settings)).performClick()
                openStorage()
                assertEmptyCache()
                compose.onNodeWithContentDescription(context.getString(R.string.offline_back)).performClick()
                fillFixture(cache, audio, file)

                openStorage()
                val cachedSize = NumberFormat.getNumberInstance(context.resources.configuration.locales[0])
                    .apply { maximumFractionDigits = 2 }.format(file.length() / 1_000.0)
                val sizeLabel = context.getString(R.string.ss30_size_kb, cachedSize)
                compose.onNodeWithText(sizeLabel).assertIsDisplayed()
                val tracks = context.resources.getQuantityString(R.plurals.ss30_tracks, 1, 1)
                compose.onNodeWithText(tracks).assertIsDisplayed()
                selectLimit(R.string.offline_cache_500)
                capture("limit-500")
                selectLimit(R.string.offline_cache_1000)
                capture("main")
                selectLimit(R.string.offline_cache_2000)
                capture("limit-2000")
                compose.onNodeWithContentDescription(context.getString(R.string.offline_back)).performClick()
                openStorage()
                compose.onNodeWithText(context.getString(R.string.offline_cache_2000)).assertIsSelected()
                assertEquals(AudioCacheLimit.GB_2, runBlocking { cache.limits.first() })

                openConfirmation()
                capture("clear-confirm")
                compose.onNodeWithText(context.getString(R.string.ss30_cancel)).performClick()
                compose.onNodeWithText(context.getString(R.string.ss30_confirm)).assertDoesNotExist()
                compose.onNodeWithText(sizeLabel).performScrollTo().assertIsDisplayed()
                assertEquals(file.length(), runBlocking { cache.bytes() })

                openConfirmation()
                compose.onNodeWithText(context.getString(R.string.ss30_confirm_clear)).performClick()
                waitForText(R.string.ss30_cleared)
                assertEmptyCache()
                assertEquals(0L, runBlocking { cache.bytes() })
                capture("clear-success")
                compose.onNodeWithContentDescription(context.getString(R.string.offline_back)).performClick()
                openStorage()
                assertEmptyCache()
                capture("empty")
            }
        } finally {
            runBlocking {
                val app = context.applicationContext as SoundScapeApplication
                cache.reviewSource(audio.copy(cacheAllowed = false), app.profile.accountId.value)
                cache.setLimit(originalLimit)
            }
            file.delete()
        }
    }

    private fun openStorage() {
        val label = context.getString(PresentationR.string.settings_cache)
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
        waitForText(R.string.ss30_used)
    }

    private fun assertEmptyCache() {
        waitForText(R.string.ss30_empty)
        compose.onNodeWithText(context.getString(R.string.ss30_empty)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.ss30_clear)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.ss30_zero_size)).performScrollTo().assertIsDisplayed()
    }

    private fun selectLimit(resource: Int) {
        val label = context.getString(resource)
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasText(label) and isSelected() and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openConfirmation() {
        compose.onNodeWithText(context.getString(R.string.ss30_clear)).performScrollTo().performClick()
        waitForText(R.string.ss30_confirm)
    }

    private fun waitForText(resource: Int) {
        val text = context.getString(resource)
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @OptIn(UnstableApi::class)
    private fun fillFixture(cache: PlaybackAudioCache, source: PlaybackSource.InApp, file: File) {
        val input = cache.factory().createDataSource()
        val spec = DataSpec.Builder().setUri(Uri.fromFile(file)).setKey(checkNotNull(cache.key(source))).build()
        try {
            input.open(spec)
            val buffer = ByteArray(8192)
            while (input.read(buffer, 0, buffer.size) >= 0) Unit
        } finally {
            input.close()
        }
        assertEquals(file.length(), runBlocking { cache.bytes() })
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(500, 5_000)
        val directory = File(checkNotNull(context.getExternalFilesDir(null)), "ss30")
        check(directory.isDirectory || directory.mkdirs())
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(directory, "$name.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }
}
