package com.soundscape.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.diary.DiaryActions
import com.soundscape.app.presentation.diary.DiaryDestination
import com.soundscape.app.presentation.diary.DiaryRecord
import com.soundscape.app.presentation.diary.DiaryRecordStatus
import com.soundscape.app.presentation.diary.DiaryScreen
import com.soundscape.app.presentation.diary.DiaryScreenState
import java.io.File
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiaryScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val paris = DiaryRecord(
        UUID.randomUUID(), "Ночная прогулка вдоль Сены — длинное название записи", LocalDate.of(2026, 10, 14),
        "Париж, Франция", "Вечерние огни у реки.", null, listOf(UUID.randomUUID()), 0,
        Visibility.PRIVATE, DiaryRecordStatus.Saved,
    )

    @Test
    fun filtersResetsSwitchesAndEmitsTypedNavigation() {
        val actions = mutableListOf<DiaryDestination>()
        show(mutableStateOf(DiaryScreenState(listOf(paris))),
            DiaryActions({}, {}, {}, { actions.add(it) }))
        compose.onNodeWithText(paris.title).assertIsDisplayed()
        capture("timeline")
        compose.onNodeWithContentDescription("Поиск записей").performClick()
        compose.onNode(hasSetTextAction()).performClick().performTextInput("Берлин")
        compose.onNodeWithText("Записей не найдено").assertIsDisplayed()
        capture("search-empty")
        compose.onNodeWithText("Сбросить фильтры").performClick()
        compose.onNodeWithContentDescription("Период").performClick()
        compose.onNode(hasText("Октябрь 2026") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Период").performClick()
        compose.onNodeWithText("Все даты").performClick()
        compose.onNodeWithText("Карта записей").performClick()
        compose.onNodeWithText("На карте пока нет записей").assertIsDisplayed()
        compose.onNodeWithText("Вернуться к хронологии").performClick()
        compose.onNodeWithText(paris.title).performClick()
        compose.runOnIdle { assertEquals(listOf(DiaryDestination.Open(paris.id)), actions) }
    }

    @Test
    fun emptyErrorRetryAndLocalStatusAreDistinct() {
        val state = mutableStateOf(DiaryScreenState())
        var retries = 0
        show(state, DiaryActions({}, {}, { retries++ }, {}))
        compose.onNodeWithText("Твой дневник пока пуст").assertIsDisplayed()
        capture("empty")
        compose.runOnIdle { state.value = DiaryScreenState(failed = true) }
        compose.onNodeWithText("Не удалось загрузить дневник").assertIsDisplayed()
        capture("error")
        compose.onNodeWithText("Повторить").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            state.value = DiaryScreenState(listOf(paris.copy(status = DiaryRecordStatus.Pending)), offline = true)
        }
        compose.onNodeWithText("Ожидает синхронизации").assertIsDisplayed()
        capture("offline-pending")
        compose.runOnIdle {
            state.value = state.value.copy(records = listOf(paris.copy(status = DiaryRecordStatus.Conflict)))
        }
        compose.onNodeWithText("Конфликт синхронизации").assertIsDisplayed()
    }

    @Test
    fun restoresTheSelectedModeAndSearchText() {
        val restore = StateRestorationTester(compose)
        restore.setContent {
            SoundScapeTheme {
                DiaryScreen(DiaryScreenState(listOf(paris)), DiaryActions({}, {}, {}, {}), "",
                    cover = { _, _ -> }, track = { null })
            }
        }
        compose.onNodeWithContentDescription("Поиск записей").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Париж")
        compose.onNodeWithText("Карта записей").performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Париж").assertIsDisplayed()
        compose.onNodeWithText("На карте пока нет записей").assertIsDisplayed()
        capture("map-no-coordinates")
    }
    private fun show(state: MutableState<DiaryScreenState>, actions: DiaryActions) {
        compose.setContent {
            SoundScapeTheme {
                Surface(Modifier.safeDrawingPadding()) {
                    DiaryScreen(state.value, actions, "", cover = { _, _ -> }, track = { "Синтетический трек" })
                }
            }
        }
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val path = File(compose.activity.getExternalFilesDir(null), "SS16-$name.png")
        path.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
