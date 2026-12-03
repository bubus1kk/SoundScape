package com.soundscape.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.debug.OfflineAcceptanceResources
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Uses the running local generator through the real workshop navigation and Hilt graph. */
class WorkshopEdgeAcceptanceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun quickPreviewStaysUnsavedUntilTheUserConfirms() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("workshopEdge") == "true")
        check(BuildConfig.SUPABASE_URL == "https://10.0.2.2:56431/" && BuildConfig.MAPTILER_API_KEY.isBlank())
        val app = instrumentation.targetContext.applicationContext as SoundScapeApplication
        val fixture = JSONObject(File(app.filesDir, "workshop-close-fixture.json").readText())
        val graph = EntryPointAccessors.fromApplication(app, OfflineAcceptanceResources::class.java)
        val library = graph.playlists()
        val title = "Integration Close confirmed playlist"
        fun titles() = runBlocking {
            library.list(ContentScope.MINE, PageRequest()).value().items.map { it.title }
        }

        runBlocking { app.profile.signIn(fixture.getString("email"), fixture.getString("password")).value() }
        try {
            assertTrue(titles().isEmpty())
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor("Создать плейлист")
                compose.onNodeWithText("Создать плейлист").performClick()
                waitFor("Генератор плейлистов")
                compose.onNodeWithText("Твой запрос *").performScrollTo().performTextReplacement("Closure Fixture Close Run")
                closeSoftKeyboard()
                compose.onNodeWithText("Сгенерировать плейлист").performClick()
                waitFor("Результат генерации")
                waitFor("Closure Fixture Mix")
                assertTrue(titles().isEmpty())

                compose.onNodeWithText("Изменить").performScrollTo().performClick()
                compose.onNodeWithText("Название плейлиста").performScrollTo().performTextReplacement(title)
                closeSoftKeyboard()
                compose.onNodeWithText("Готово").performScrollTo().performClick()
                compose.onNodeWithText("Сохранить плейлист").performClick()
                compose.onNodeWithText("Подтвердить сохранение").performClick()
                waitFor("Плейлист сохранён")
                assertEquals(listOf(title), titles())
            }
        } finally {
            runBlocking { app.profile.signOut() }
        }
    }

    private fun waitFor(label: String) {
        compose.waitUntil(20_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    private fun <T> DomainResult<T>.value(): T = when (this) {
        is DomainResult.Success -> value
        is DomainResult.Failure -> error("Local Android adapter failed: $error")
    }
}
