package com.soundscape.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.soundscape.app.presentation.home.HomeLayout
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
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.DomainResult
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

    @Test fun wideSelectionOpensTheChosenId() {
        val actions = mutableListOf<DiaryDestination>()
        val berlin = paris.copy(id = UUID.randomUUID(), title = "Прогулка по Берлину", location = "Берлин")
        val layout = mutableStateOf(HomeLayout.Tablet)
        compose.setContent {
            SoundScapeTheme {
                Surface(Modifier.safeDrawingPadding()) {
                    DiaryScreen(DiaryScreenState(listOf(paris, berlin)), DiaryActions({}, {}, {}, { actions.add(it) }),
                        "", cover = { _, _ -> }, track = { null }, layout = layout.value)
                }
            }
        }
        compose.onNodeWithText(berlin.title).performClick()
        compose.onNodeWithText("Выбранная запись").performScrollTo()
        capture("tablet")
        compose.onNodeWithText("Открыть запись").performScrollTo().performClick()
        compose.runOnIdle { layout.value = HomeLayout.Landscape }
        compose.onNodeWithText(paris.title).performClick()
        compose.onNodeWithText("Открыть запись").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(DiaryDestination.Open(berlin.id), DiaryDestination.Open(paris.id)), actions)
        }
    }

    @Test fun portraitShowsMixedCardsAndTwoMonthHeadings() {
        val photo = paris.copy(title = "Ночной Париж", photoCount = 1,
            body = "Огни набережной, вечерняя прогулка и музыка, которая теперь напоминает об этом городе.")
        val plain = paris.copy(id = UUID.randomUUID(), title = "Прогулка по Берлину", body = null,
            date = LocalDate.of(2026, 9, 22), location = "Берлин, Германия")
        compose.setContent {
            SoundScapeTheme {
                Box(Modifier.safeDrawingPadding()) {
                    Box(Modifier.size(393.dp, 682.dp).testTag("timeline")) {
                        DiaryScreen(DiaryScreenState(listOf(plain, photo)), DiaryActions({}, {}, {}, {}), "",
                            cover = { _, modifier -> Box(modifier.background(SoundScapeTheme.colors.primarySoft)) },
                            track = { "Midnight City · M83" })
                    }
                }
            }
        }
        compose.onNodeWithText("Октябрь 2026").assertIsDisplayed()
        compose.onNodeWithText("Сентябрь 2026").assertIsDisplayed()
        val bitmap = compose.onNodeWithTag("timeline").captureToImage().asAndroidBitmap()
        File(compose.activity.getExternalFilesDir(null), "SS16-mixed.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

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
        compose.onNodeWithText("Сбросить фильтры").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(paris.title).assertIsDisplayed()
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
    fun dateSearchOpensOnlyMatchingEntryAndCreateUsesEditor() {
        val actions = mutableListOf<DiaryDestination>()
        val other = paris.copy(id = UUID.randomUUID(), title = "Другая запись", date = paris.date?.minusDays(1))
        show(mutableStateOf(DiaryScreenState(listOf(other, paris))),
            DiaryActions({}, {}, {}, { actions.add(it) }))
        compose.onNodeWithContentDescription("Создать запись").performClick()
        compose.onNodeWithContentDescription("Поиск записей").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("14.10.2026")
        compose.onNodeWithText(other.title).assertDoesNotExist()
        compose.onNodeWithText(paris.title).performClick()
        compose.runOnIdle {
            assertEquals(listOf(DiaryDestination.Create, DiaryDestination.Open(paris.id)), actions)
        }
    }

    @Test
    fun loadingGuestOfflineAndUnavailableMapProtectTheDraft() {
        val state = mutableStateOf(DiaryScreenState(loading = true))
        val actions = mutableListOf<DiaryDestination>()
        show(state, DiaryActions({}, {}, {}, { actions.add(it) }))
        compose.onNodeWithText("Загружаем дневник…").assertIsDisplayed()
        compose.runOnIdle { state.value = DiaryScreenState(offline = true) }
        compose.onNodeWithText("Нет сохранённых записей").assertIsDisplayed()
        val point = (GeoPoint.create(48.85, 2.35) as DomainResult.Success).value
        val draft = paris.copy(point = point, status = DiaryRecordStatus.Draft, saved = false)
        compose.runOnIdle { state.value = DiaryScreenState(listOf(draft), offline = true) }
        compose.onNodeWithText("Карта записей").performClick()
        compose.onNodeWithText("Карта недоступна без интернета").assertIsDisplayed()
        capture("map-offline")
        compose.onNodeWithText("Вернуться к хронологии").performClick()
        compose.onNodeWithText(draft.title).performClick()
        compose.runOnIdle {
            assertEquals(listOf(DiaryDestination.ResumeDraft(draft.id)), actions)
            state.value = DiaryScreenState(guest = true)
        }
        compose.onNodeWithText("Войди, чтобы открыть дневник").assertIsDisplayed()
        compose.onNodeWithText(draft.title).assertDoesNotExist()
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
            state.value = DiaryScreenState(listOf(paris.copy(status = DiaryRecordStatus.Draft)), offline = true)
        }
        compose.onNodeWithText("Черновик").assertIsDisplayed()
        capture("offline-draft")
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
