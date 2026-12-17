package com.soundscape.app

import android.graphics.Bitmap
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import androidx.activity.ComponentActivity
import com.soundscape.app.navigation.AppBottomBar
import com.soundscape.app.navigation.AppDestination
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.editor.EditorActions
import com.soundscape.app.presentation.editor.EditorPhase
import com.soundscape.app.presentation.editor.EditorScreenState
import com.soundscape.app.presentation.editor.EditorTrack
import com.soundscape.app.presentation.editor.EditorTrackPicker
import com.soundscape.app.presentation.editor.EditorTrackSearch
import com.soundscape.app.presentation.editor.PlaylistEditorForm
import com.soundscape.app.presentation.editor.PlaylistEditorScreen
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PlaylistEditorScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val artists = ArtistTapProbe(compose)
    private val first = EditorTrack(UUID(0, 1), "Контрольный трек", "Исполнитель")
    private val second = EditorTrack(UUID(0, 2), "Другой трек", "Другой исполнитель")

    @Test
    fun createsPlaylistWithCatalogSelectionAndKeepsInputAfterSaveFailure() {
        var form by mutableStateOf(PlaylistEditorForm())
        var phase by mutableStateOf(EditorPhase.Ready)
        var picker by mutableStateOf(false)
        var attempts = 0
        show {
            PlaylistEditorScreen(EditorScreenState(form, phase, false, true, false, false, false),
                actions({ form = form.copy(input = it) }, { picker = true }, {
                    attempts++
                    phase = EditorPhase.SaveFailed
                })) {}
            if (picker) EditorTrackPicker(EditorTrackSearch(results = listOf(first, second)),
                form.input.trackIds, false, {}, { form = form.add(it) }, {}) { picker = false }
        }
        compose.onNodeWithText("Создать плейлист").assertIsNotEnabled()
        capture("create")
        compose.onNodeWithContentDescription("Название плейлиста").performTextReplacement("Тест SS04")
        compose.onNodeWithContentDescription("Описание").performTextReplacement("Данные сохраняются")
        compose.onNodeWithText("Добавить").performScrollTo().performClick()
        artists.check("Исполнитель", first.id)
        compose.onNodeWithContentDescription("Добавить «Контрольный трек»").performClick()
        capture("track-picker")
        compose.onNodeWithText("Готово").performClick()
        compose.onNodeWithText("Создать плейлист").performClick()
        compose.onNodeWithText("Не удалось сохранить изменения").performScrollTo().assertIsDisplayed()
        capture("save-error")
        compose.runOnIdle {
            assertEquals(1, attempts)
            assertEquals(listOf(first.id), form.input.trackIds)
            assertEquals("Данные сохраняются", form.input.description)
        }
    }

    @Test
    fun editingCanRemoveAnOccurrenceAndSaveTheNewOrderedList() {
        var form by mutableStateOf(PlaylistEditorForm(
            PlaylistInput("Тестовый плейлист", Visibility.PRIVATE, listOf(first.id, second.id)),
            mapOf(first.id to first, second.id to second),
        ))
        var saved: List<UUID>? = null
        show {
            PlaylistEditorScreen(EditorScreenState(form, EditorPhase.Ready, true, true, false, false, false),
                actions({ form = form.copy(input = it) }, {}, { saved = form.input.trackIds },
                    { form = form.remove(it) })) {}
        }
        capture("edit")
        artists.check("Исполнитель", first.id, scroll = true)
        compose.onNodeWithContentDescription("Удалить «Контрольный трек»").performScrollTo().performClick()
        compose.onNodeWithText("Сохранить изменения").performClick()
        compose.runOnIdle { assertEquals(listOf(second.id), saved) }
    }

    @Test
    fun draggingTrackPreviewsThenSavesNewOrder() {
        var form by mutableStateOf(PlaylistEditorForm(
            PlaylistInput("Порядок", Visibility.PRIVATE, listOf(first.id, second.id)),
            mapOf(first.id to first, second.id to second),
        ))
        var saved: List<UUID>? = null
        show {
            val actions = actions({}, {}, { saved = form.input.trackIds })
            PlaylistEditorScreen(EditorScreenState(form, EditorPhase.Ready, true, true, false, false, false),
                actions.copy(move = { from, to -> form = form.move(from, to) })) {}
        }
        val source = compose.onNodeWithContentDescription("Изменить порядок «Другой трек»")
        val target = compose.onNodeWithContentDescription("Изменить порядок «Контрольный трек»")
        source.performScrollTo()
        val before = source.fetchSemanticsNode().boundsInRoot
        val top = target.fetchSemanticsNode().boundsInRoot.center.y
        compose.mainClock.autoAdvance = false
        try {
            source.performTouchInput {
                down(center)
                moveTo(center + Offset(0f, (top - before.center.y) * .75f), delayMillis = 100)
            }
            compose.mainClock.advanceTimeBy(300)
            check(source.fetchSemanticsNode().boundsInRoot.width < before.width)
            check(target.fetchSemanticsNode().boundsInRoot.center.y > top)
            compose.runOnIdle { assertEquals(listOf(first.id, second.id), form.input.trackIds) }
            capture("drag")
            source.performTouchInput { up() }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
        capture("reordered")
        compose.onNodeWithText("Сохранить изменения").performClick()
        compose.runOnIdle { assertEquals(listOf(second.id, first.id), saved) }
    }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        val dark = InstrumentationRegistry.getArguments().getString("ss04Dark") == "true"
        val mode = if (dark) SoundScapeMode.Dark else SoundScapeMode.Light
        val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        compose.activityRule.scenario.onActivity { it.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars) }
        artists.setContent {
            SoundScapeTheme(ThemeOptions(mode = mode)) {
                Column(Modifier.fillMaxSize().background(SoundScapeTheme.colors.background).statusBarsPadding()) {
                    Box(Modifier.weight(1f)) { content() }
                    AppBottomBar(AppDestination.Library.route) {}
                }
            }
        }
    }

    private fun capture(name: String) {
        val args = InstrumentationRegistry.getArguments()
        if (args.getString("ss04Screenshots") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val directory = requireNotNull(context.getExternalFilesDir("ui-ss04"))
        val suffix = if (args.getString("ss04Dark") == "true") "-dark" else ""
        compose.waitForIdle()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(directory, "$name$suffix.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun actions(
        change: (PlaylistInput) -> Unit, picker: () -> Unit, save: () -> Unit, remove: (Int) -> Unit = {},
    ) = EditorActions({}, change, {}, picker, remove, { _, _ -> }, save, {}, {})
}
