package com.soundscape.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.*
import com.soundscape.app.core.domain.repository.*
import com.soundscape.app.navigation.AppBottomBar
import com.soundscape.app.navigation.AppDestination
import com.soundscape.app.navigation.GENERATOR_ROUTE
import com.soundscape.app.navigation.PLAYLIST_EDITOR_RESULT
import com.soundscape.app.navigation.openNested
import com.soundscape.app.navigation.installWorkshopRoutes
import com.soundscape.app.presentation.generation.GenerationForm
import com.soundscape.app.presentation.generation.GenerationMode
import com.soundscape.app.presentation.generation.PlaylistGeneratorScreen
import com.soundscape.app.presentation.generation.PlaylistWorkshopViewModel
import com.soundscape.app.presentation.generation.WorkshopPlayback
import com.soundscape.app.presentation.generation.WorkshopState
import com.soundscape.app.playback.PlaybackCoordinator
import com.soundscape.app.playback.PlaybackResources
import dagger.hilt.android.EntryPointAccessors
import java.time.Instant
import org.junit.After
import org.junit.Before
import com.soundscape.app.presentation.R as PresentationR
import java.io.File
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlaylistWorkshopTest {
    @get:Rule val compose = createComposeRule()

    @Test fun navigatesEditsRecoversUncertainSaveAndPreservesDraft() {
        val fixture = Fixture()
        val saved = SavedStateHandle()
        val store = ViewModelStore()
        val model = fixture.model(saved)
        compose.runOnUiThread { store.put("workshop", model) }
        val playing = mutableStateOf<UUID?>(null)
        val tabRequests = MutableSharedFlow<String>(extraBufferCapacity = 1)
        val artists = ArtistTapProbe(compose)
        artists.setContent {
            SoundScapeTheme {
                val controller = rememberNavController()
                Scaffold(bottomBar = {
                    AppBottomBar(AppDestination.Music.route) { tabRequests.tryEmit(it.route) }
                }) { padding ->
                    NavHost(controller, AppDestination.Music.route, Modifier.padding(padding)) {
                        composable(AppDestination.Music.route) {
                            androidx.compose.material3.Button({ controller.openNested(GENERATOR_ROUTE) }) {
                                Text("Начать генерацию")
                            }
                        }
                        composable(AppDestination.Library.route) {
                            if (it.savedStateHandle.get<Boolean>(PLAYLIST_EDITOR_RESULT) == true) {
                                Text("Обновить мои плейлисты")
                            }
                        }
                        installWorkshopRoutes(controller, null, modelFor = { model }, signIn = {},
                            previewFor = { state ->
                                WorkshopPlayback(playing.value) { index ->
                                    val id = state.draft?.tracks?.get(index)?.id
                                    playing.value = id.takeUnless { it == playing.value }
                                }
                            }, resultTabRequests = tabRequests)
                        composable("playlist/{playlistId}?origin={origin}") {
                            Text("Сохранённый ID: " + it.arguments?.getString("playlistId"))
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Начать генерацию").performClick()
        waitFor("Генератор плейлистов")
        screenshot("SS14-fixture")
        compose.onNodeWithText("Твой запрос *").performScrollTo().performTextReplacement("Ночная поездка")
        compose.awaitActivityFocus()
        closeSoftKeyboard()
        compose.onNodeWithText("Сгенерировать плейлист").performClick()
        waitFor("Результат генерации")
        waitFor("Fantasia Blu (lofi house mix)", scroll = true)
        artists.check("Blake Tree", fixture.second, scroll = true)
        compose.onNodeWithText("Карта").performClick()
        waitFor("Выйти без сохранения?")
        compose.onNodeWithText("Продолжить редактирование").performClick()
        waitFor("Результат генерации")
        assertEquals(1, fixture.generations)
        assertEquals("Ночная поездка", (fixture.request as GenerationRequest.Quick).prompt)
        screenshot("SS15-fixture")
        compose.onNodeWithText("Изменить").performScrollTo().performClick()
        compose.onNodeWithText("Название плейлиста").performScrollTo().performTextReplacement("Изменённая подборка")
        compose.onNodeWithText("Описание").performScrollTo().performTextReplacement("Описание после редактирования")
        compose.awaitActivityFocus()
        closeSoftKeyboard()
        compose.onNodeWithText("Готово").performScrollTo().performClick()
        verifyTrackControls()
        compose.onNodeWithContentDescription("Удалить: Fantasia Blu (lofi house mix)").performScrollTo().performClick()
        compose.onNodeWithText("Добавить из каталога").performScrollTo().performClick()
        compose.onNodeWithText("Поиск по названию или исполнителю").performTextReplacement("Love me")
        closeSoftKeyboard()
        waitFor(fixture.extra.title, scroll = true)
        artists.check("Beats Love", fixture.extra.id)
        compose.onNodeWithText(fixture.extra.title).performClick()
        compose.onNodeWithTag("workshop-lookup-done").performClick()
        compose.onNodeWithContentDescription("Назад").performClick()
        waitFor("Выйти без сохранения?")
        compose.onNodeWithText("Вернуться к запросу").performClick()
        waitFor("Генератор плейлистов")
        compose.onNodeWithText("Вернуться к результату").performScrollTo().performClick()
        waitFor("Результат генерации")
        assertEquals(1, fixture.generations)

        compose.runOnIdle {
            val restored = fixture.model(saved)
            val restoredStore = ViewModelStore().apply { put("restored", restored) }
            val draft = requireNotNull(restored.state.value.draft)
            assertEquals("Изменённая подборка", draft.title)
            assertEquals("Описание после редактирования", draft.description)
            assertEquals(listOf(fixture.first, fixture.extra.id), draft.input().trackIds)
            assertEquals("Ночная поездка", restored.state.value.form.quick)
            restoredStore.clear()
        }
        compose.onNodeWithText("Сохранить плейлист").performClick()
        compose.onNodeWithText("Подтвердить сохранение").performClick()
        waitFor("Проверить сохранение")
        assertEquals(1, fixture.creates)
        compose.runOnIdle { model.save(); model.save() }
        waitFor("Плейлист сохранён")
        assertEquals(1, fixture.creates)
        assertEquals(1, fixture.reads)
        assertEquals("Изменённая подборка", fixture.received?.title)
        assertEquals("Описание после редактирования", fixture.received?.description)
        assertEquals(listOf(fixture.first, fixture.extra.id), fixture.received?.trackIds)
        assertEquals(1, fixture.generations)
        val savedId = requireNotNull(model.state.value.draft).id
        compose.onNodeWithText("Открыть плейлист").performClick()
        waitFor("Сохранённый ID: $savedId")
        compose.awaitActivityFocus()
        pressBack()
        waitFor("Плейлист сохранён")
        compose.onNodeWithText("Моя медиатека").performClick()
        waitFor("Обновить мои плейлисты")
        compose.awaitActivityFocus()
        pressBack()
        waitFor("Начать генерацию")
        assertEquals(1, fixture.creates)
        compose.runOnIdle { store.clear() }
    }

    @Test fun capturesGeneratorVisualStatesWithoutProductionCalls() {
        val fixture = Fixture()
        val model = fixture.model(SavedStateHandle())
        val paris = SearchHit(SearchCategory.PLACE, UUID(0, 41), "Париж", "Франция", null, null)
        val berlin = SearchHit(SearchCategory.PLACE, UUID(0, 42), "Берлин", "Германия", null, null)
        val quick = GenerationForm(quick = "Музыка для ночной поездки по городу")
        val base = WorkshopState(quick, null, fixture.accountId.value, sessionReady = true)
        val states = listOf(
            "quick-empty" to base.copy(form = quick.copy(quick = "")),
            "quick-filled" to base,
            "advanced" to base.copy(form = quick.copy(mode = GenerationMode.ADVANCED, advanced = quick.quick,
                genre = SearchOption(1, "Электроника"), mood = SearchOption(1, "Ночное"), onlyInApp = true)),
            "place-empty" to base.copy(form = quick.copy(mode = GenerationMode.PLACE)),
            "place-filled" to base.copy(form = quick.copy(mode = GenerationMode.PLACE, place = paris)),
            "journey" to base.copy(form = quick.copy(mode = GenerationMode.JOURNEY, stops = listOf(paris, berlin))),
            "loading" to base.copy(generating = true),
            "error" to base.copy(generationError = DomainError.Server),
            "no-candidates" to base.copy(generationError = DomainError.NoCandidates),
            "instrumental" to base.copy(generationError = DomainError.Validation("prompt", "no_verified_instrumentals")),
            "quota" to base.copy(generationError = DomainError.RateLimited()),
            "offline" to base,
            "auth" to base.copy(account = null, generationError = DomainError.Unauthenticated),
        )
        val index = mutableStateOf(0)
        val chrome = mutableStateOf(true)
        val store = ViewModelStore()
        compose.runOnUiThread { store.put("generator", model) }
        compose.setContent {
            SoundScapeTheme {
                val (name, state) = states[index.value]
                Scaffold(bottomBar = { if (chrome.value) AppBottomBar(AppDestination.Music.route) {} }) { padding ->
                    key(name) {
                        androidx.compose.foundation.layout.Box(Modifier.padding(padding)) {
                            PlaylistGeneratorScreen(state, model, name == "offline", {}, {}, {}, { chrome.value = it })
                        }
                    }
                }
            }
        }
        states.forEachIndexed { i, (name, _) ->
            compose.runOnIdle { index.value = i }
            waitFor(when (name) {
                "offline" -> "Нет подключения к интернету"
                "auth" -> "Необходимо войти в аккаунт"
                "quota" -> "Лимит генераций исчерпан"
                "instrumental" -> "Нет подходящих треков с подтверждённым отсутствием вокала"
                else -> "Генератор плейлистов"
            })
            val heading = when (name) {
                "advanced" -> "Расширенный запрос"
                "place-empty", "place-filled" -> "Музыка по месту"
                "journey" -> "Музыка по маршруту"
                else -> null
            }
            if (heading != null) {
                val pixels = when (name) {
                    "advanced" -> 470f
                    "place-empty" -> 275f
                    "place-filled" -> 270f
                    else -> 440f
                }
                compose.onNode(hasScrollAction() and hasAnyDescendant(hasText(heading)))
                    .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }
            }
            compose.waitForIdle()
            android.os.SystemClock.sleep(300)
            if (InstrumentationRegistry.getArguments().getString("ss14Visual") == "true") screenshot("SS14-$name")
        }
        assertEquals(0, fixture.generations)
        compose.runOnIdle { store.clear() }
    }

    @Test fun journeyDragPersistsOrderAcrossResultAndRegeneration() {
        val fixture = Fixture()
        val saved = SavedStateHandle()
        val model = fixture.model(saved)
        val store = ViewModelStore()
        compose.runOnUiThread { store.put("journey", model) }
        compose.setContent {
            SoundScapeTheme {
                val controller = rememberNavController()
                NavHost(controller, GENERATOR_ROUTE) {
                    installWorkshopRoutes(controller, null, modelFor = { model }, signIn = {})
                }
            }
        }
        compose.onNodeWithText("По маршруту").performScrollTo().performClick()
        waitFor("Музыка по маршруту", scroll = true)
        val places = fixture.routePlaces.take(3)
        val first = places[0].title
        val second = places[1].title
        val third = places[2].title

        addJourneyPlace(first)
        addJourneyPlace(second)
        assertRoute(model, first, second)
        dragStop(first, second)
        assertRoute(model, second, first)

        addJourneyPlace(third)
        dragStop(second, third)
        assertRoute(model, first, third, second)
        dragStop(second, first)
        assertRoute(model, second, first, third)

        dragStop(second, third, cancelled = true)
        assertRoute(model, second, first, third)
        val moveDown = stopHandle(second).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .single { it.label == "Переместить ниже" }
        compose.runOnIdle { check(moveDown.action()) }
        assertRoute(model, first, second, third)
        screenshot("SS14-journey-drag")

        compose.onNodeWithText("Сгенерировать плейлист").performClick()
        waitFor("Результат генерации")
        assertEquals(places.map { it.id }, (fixture.request as GenerationRequest.Journey).stops.map { it.id })
        compose.runOnIdle {
            val restored = fixture.model(saved)
            store.put("restored", restored)
            val route = restored.state.value.form.request() as GenerationRequest.Journey
            assertEquals(listOf(JourneyStopKind.PLACE, JourneyStopKind.PIN, JourneyStopKind.PLACE),
                route.stops.map { it.kind })
            assertEquals(fixture.request, route)
        }
        compose.onNodeWithContentDescription("Назад").performClick()
        val returnToRequest = compose.onAllNodesWithText("Вернуться к запросу")
        if (returnToRequest.fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Вернуться к запросу").performClick()
        }
        waitFor("Генератор плейлистов")
        waitFor("Вернуться к результату", scroll = true)
        assertRoute(model, first, second, third)
        dragStop(third, first)
        assertRoute(model, third, first, second)
        compose.onNodeWithText("Сгенерировать плейлист").performClick()
        waitFor("Результат генерации")
        assertEquals(listOf(places[2].id, places[0].id, places[1].id),
            (fixture.request as GenerationRequest.Journey).stops.map { it.id })
        compose.runOnIdle { store.clear() }
    }

    @Test fun journeyDragAutoScrollsAtViewportEdge() {
        val fixture = Fixture()
        val model = fixture.model(SavedStateHandle())
        val store = ViewModelStore()
        compose.runOnUiThread {
            store.put("journey-scroll", model)
            model.form { it.copy(mode = GenerationMode.JOURNEY, stops = fixture.routePlaces) }
        }
        compose.setContent {
            SoundScapeTheme {
                val state by model.state.collectAsState()
                PlaylistGeneratorScreen(state, model, false, {}, {}, {})
            }
        }
        val first = fixture.routePlaces.first()
        stopHandle(first.title).performScrollTo()
        val viewport = compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Места маршрута")))
        val start = stopHandle(first.title).fetchSemanticsNode().boundsInRoot.center
        val top = viewport.fetchSemanticsNode().boundsInRoot.topLeft
        compose.mainClock.autoAdvance = false
        try {
            viewport.performTouchInput {
                down(start - top)
                advanceEventTime(650)
                moveTo(Offset(start.x - top.x, height - 12f), delayMillis = 180)
            }
            compose.mainClock.advanceTimeBy(1_000)
            viewport.performTouchInput { up() }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle {
            val position = model.state.value.form.stops.indexOfFirst { it.id == first.id }
            check(position >= 2) { "Edge scroll moved the first stop to position $position" }
            assertEquals(fixture.routePlaces.size, model.state.value.form.stops.size)
            store.clear()
        }
        screenshot("SS14-journey-autoscroll")
    }

    private fun verifyTrackControls() {
        val first = "Fantasia Blu (lofi house mix)"
        val second = "lofi type beat"
        compose.onNodeWithText("Слушать").assertDoesNotExist()
        compose.onNodeWithContentDescription("Слушать: $first").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Пауза: $first").performClick()
        compose.onNodeWithText("Изменить порядок").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Слушать: $first").assertDoesNotExist()
        compose.onNodeWithContentDescription("Удалить: $first").assertDoesNotExist()
        stopHandle(second).performScrollTo()
        screenshot("SS15-reorder")
        val start = stopHandle(second).fetchSemanticsNode().boundsInRoot.center
        val end = stopHandle(first).fetchSemanticsNode().boundsInRoot.center
        stopHandle(second).performTouchInput {
            down(center)
            moveTo(center + Offset(0f, (end.y - start.y) * .75f), delayMillis = 100)
            up()
        }
        compose.onNodeWithText("Готово").performScrollTo().performClick()
        compose.onNodeWithText(second).performScrollTo().assertIsDisplayed()
        assertTrue(
            compose.onNodeWithText(second).fetchSemanticsNode().boundsInRoot.top <
                compose.onNodeWithText(first).fetchSemanticsNode().boundsInRoot.top
        )
        compose.onNodeWithContentDescription("Слушать: $second").assertIsDisplayed()
        screenshot("SS15-controls")
    }

    private fun addJourneyPlace(title: String) {
        compose.onNodeWithText("Добавить место").performScrollTo().performClick()
        compose.onNodeWithText("Название места").performTextReplacement(title.removePrefix("Место "))
        waitFor(title)
        compose.onNodeWithText(title).performClick()
    }

    private fun stopHandle(title: String) = compose.onNodeWithContentDescription("Изменить порядок: $title", useUnmergedTree = true)

    private fun dragStop(from: String, to: String, cancelled: Boolean = false) {
        compose.onNodeWithText("Добавить место").performScrollTo()
        val start = stopHandle(from).fetchSemanticsNode().boundsInRoot.center
        val end = stopHandle(to).fetchSemanticsNode().boundsInRoot.center
        stopHandle(from).performTouchInput {
            down(center)
            advanceEventTime(650)
            val delta = end.y - start.y
            moveTo(center + Offset(0f, delta * .5f), delayMillis = 80)
            moveTo(center + Offset(0f, delta + if (delta > 0) 10f else -10f), delayMillis = 140)
            if (cancelled) cancel() else up()
        }
    }

    private fun assertRoute(model: PlaylistWorkshopViewModel, vararg titles: String) {
        compose.runOnIdle { assertEquals(titles.toList(), model.state.value.form.stops.map { it.title }) }
    }

    private fun waitFor(label: String, scroll: Boolean = false) {
        compose.waitUntil(8_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        val node = compose.onNodeWithText(label)
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed()
    }

    private class Fixture : ProfileSession, PlaylistGenerator, PlaylistRepository, GlobalSearchRepository, TrackMetadataReader {
        private val owner = UUID(0, 17)
        val first = UUID.fromString("c34008ef-f3de-466f-ba64-333011dd15fe")
        val second = UUID.fromString("a0dfd280-b98e-4836-9363-8a884ea21480")
        val extra = SearchHit(SearchCategory.TRACK, UUID.fromString("69fc9ed9-3b57-490a-8003-643b02c705a1"),
            "Lofi Type Beat  Love me", "Beats Love", null, TrackAvailability.EXTERNAL_ONLY)
        private val tracks = listOf(
            Track(first, "lofi type beat", "[bsdu]", 334.seconds, TrackAvailability.EXTERNAL_ONLY),
            Track(second, "Fantasia Blu (lofi house mix)", "Blake Tree", 258.seconds, TrackAvailability.EXTERNAL_ONLY),
            Track(extra.id, extra.title, "Beats Love", 191.seconds, TrackAvailability.EXTERNAL_ONLY),
        ).associateBy { it.id }
        val routePlaces = (1..24).map { index ->
            SearchHit(SearchCategory.PLACE, UUID(0, 100L + index), "Место маршрута $index", null, null, null,
                if (index == 2) SearchPlaceKind.PIN else SearchPlaceKind.PLACE)
        }
        override val accountId = MutableStateFlow<UUID?>(owner)
        override val history = MutableStateFlow(emptyList<String>())
        var generations = 0
        var request: GenerationRequest? = null
        var creates = 0
        var reads = 0
        var received: PlaylistInput? = null
        private var stored: Playlist? = null

        fun model(handle: SavedStateHandle) =
            PlaylistWorkshopViewModel(handle, this, this, this, this, this)

        override suspend fun restore() = Unit
        override suspend fun signOut() { accountId.value = null }
        override suspend fun currentUser() = DomainResult.Success(UserProfile(owner, "fixture"))
        override suspend fun signIn(email: String, password: String) = currentUser()

        override suspend fun generate(request: GenerationRequest): DomainResult<GeneratedPlaylistDraft> {
            generations++
            this.request = request
            return DomainResult.Success(GeneratedPlaylistDraft("Тестовая подборка", "Ответ тестового каталога",
                listOf(GeneratedItem(second, availability = TrackAvailability.IN_APP),
                    GeneratedItem(first, availability = TrackAvailability.IN_APP)), listOf("Проверочный ответ")))
        }

        override suspend fun create(id: UUID, input: PlaylistInput): DomainResult<Playlist> {
            creates++
            received = input
            stored = Playlist(id, owner, input.title, input.visibility, input.trackIds.map { trackId ->
                PlaylistItem(tracks.getValue(trackId))
            }, 1, description = input.description)
            return DomainResult.Failure(DomainError.Network)
        }

        override suspend fun update(id: UUID, expectedRevision: Long, input: PlaylistInput): DomainResult<Playlist> =
            DomainResult.Failure(DomainError.VersionConflict)

        override suspend fun get(id: UUID): DomainResult<Playlist> {
            reads++
            return stored?.let { DomainResult.Success(it) } ?: DomainResult.Failure(DomainError.NotFound)
        }

        override suspend fun rememberQuery(query: String) = Unit
        override suspend fun clearHistory() = Unit
        override suspend fun options(facet: SearchFacet) = DomainResult.Success(emptyList<SearchOption>())
        override suspend fun search(request: GlobalSearch, limit: Int, offset: Int) =
            DomainResult.Success(Page(
                if (request.category == SearchCategory.PLACE) routePlaces.filter {
                    (request.includePublicMusicPins || it.placeKind != SearchPlaceKind.PIN) &&
                        it.title.endsWith(request.query)
                }
                else listOf(extra), false,
            ))

        override suspend fun read(ids: List<UUID>) = DomainResult.Success(ids.map {
            val track = tracks.getValue(it)
            TrackMetadata(it, track.title, track.artist, track.duration.inWholeMilliseconds)
        })
    }
}

class PlaylistWorkshopNavigationTest {
    // MainActivity is the only activity hosting Compose and receiving the injected touches.
    @get:Rule val compose = createEmptyComposeRule()

    // Keep Home's creation card available even when both CI catalog requests fail.
    private val event = ListeningEvent(UUID.randomUUID(), UUID.randomUUID(), Instant.now())
    private val history by lazy {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        EntryPointAccessors.fromApplication(context, PlaybackResources::class.java).history()
    }

    @Before fun prepareHome() = runBlocking {
        check(history.record(LocalAccountScope.Guest, event) is DomainResult.Success)
    }

    @After fun cleanUpHome() = runBlocking {
        check(history.delete(LocalAccountScope.Guest, event.id) is DomainResult.Success)
    }

    private fun awaitHomeHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val label = context.getString(PresentationR.string.home_recording_unknown)
        compose.waitUntil(8_000) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun opensGeneratorFromHomeAndRestoresPromptAfterActivityRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            awaitHomeHistory()
            compose.onNodeWithTag("home-feed").performScrollToNode(hasText("Создать плейлист"))
            compose.onNodeWithText("Создать плейлист").assertIsDisplayed().performClick()
            waitFor("Генератор плейлистов")
            compose.onNodeWithText("Твой запрос *").performScrollTo().performTextReplacement("Мелодии для прогулки")
            compose.awaitActivityFocus()
            closeSoftKeyboard()
            compose.onNodeWithText("Расширенный").performScrollTo().performClick()
            waitFor("Расширенный запрос")
            compose.onNodeWithText("По месту").performScrollTo().performClick()
            waitFor("Музыка по месту")
            compose.onNodeWithText("Выбрать место").performScrollTo().performClick()
            waitFor("Название места")
            compose.onNodeWithTag("workshop-lookup-done").performClick()
            compose.onNodeWithText("По маршруту").performScrollTo().performClick()
            waitFor("Музыка по маршруту")
            compose.onNodeWithText("Быстрый").performScrollTo().performClick()
            activity.recreate()
            waitFor("Генератор плейлистов")
            waitFor("Мелодии для прогулки")
            screenshot("SS14-app")
        }
    }

    @Test fun tabSwitchKeepsGeneratorPromptUntilExplicitReopen() {
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            awaitHomeHistory()
            val home = compose.onNodeWithTag("home-feed")
            val create = hasText("Создать плейлист") or hasText("Создать с ИИ")
            home.performScrollToNode(create)
            compose.onNode(create).performClick()
            waitFor("Генератор плейлистов")
            compose.onNodeWithText("Твой запрос *").performScrollTo().performTextReplacement("Весенний вечер")
            compose.awaitActivityFocus()
            closeSoftKeyboard()
            compose.onNodeWithText("Карта").performClick()
            compose.onNodeWithText("Карта").assertIsSelected()
            activity.recreate()
            compose.onNodeWithText("Музыка").performClick()
            compose.onNode(create).assertIsDisplayed().performClick()
            waitFor("Генератор плейлистов")
            compose.onNodeWithText("Весенний вечер").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun musicAndMapSearchKeepSeparateQueriesAcrossTabSwitches() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val search = context.getString(PresentationR.string.home_search)
        val mapSearch = context.getString(PresentationR.string.search_title)
        val homeSearch = compose.onNode(hasText(search) or hasContentDescription(search))
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            awaitHomeHistory()
            homeSearch.performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("A")
            compose.awaitActivityFocus()
            closeSoftKeyboard()
            compose.onNodeWithText("Карта").performClick()
            compose.onNodeWithContentDescription(mapSearch).performClick()
            compose.onNodeWithText("Карта").assertIsSelected()
            // History is shared. Only the editable query belongs to this search entry.
            compose.onNode(hasSetTextAction() and hasText("A")).assertDoesNotExist()
            compose.onNode(hasSetTextAction()).performTextReplacement("B")
            compose.awaitActivityFocus()
            closeSoftKeyboard()
            compose.onNodeWithText("Музыка").performClick()
            compose.onNodeWithTag("home-feed").assertExists()
            activity.recreate()
            homeSearch.performClick()
            compose.onNodeWithText("Музыка").assertIsSelected()
            compose.onNode(hasSetTextAction() and hasText("A")).assertIsDisplayed()
            compose.onNodeWithText("Карта").performClick()
            compose.onNodeWithContentDescription(mapSearch).performClick()
            compose.onNode(hasSetTextAction() and hasText("B")).assertIsDisplayed()
            compose.awaitActivityFocus()
            pressBack()
            compose.onNodeWithText("Карта").assertIsSelected()
            compose.onNodeWithText("Музыка").performClick()
            compose.onNodeWithTag("home-feed").assertExists()
            screenshot("SS01-tabs")
        }
    }

    @Test fun generatorAndSearchReuseHomeMiniPlayerAndOpenFullPlayer() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audio = File.createTempFile("ss14-player-", ".wav", context.cacheDir)
        try {
            writePcmFixture(audio, durationSeconds = 60)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var player: PlaybackCoordinator
                scenario.onActivity { player = it.playbackCoordinator }
                val previous = player.state.value
                try {
                    runBlocking { player.restore(PlaybackQueue(), Duration.ZERO) }
                    awaitHomeHistory()
                    val home = compose.onNodeWithTag("home-feed")
                    val miniPlayer = compose.onNodeWithTag("home-mini-player")
                    val create = compose.onNodeWithText("Создать плейлист")
                    home.performScrollToNode(hasText("Создать плейлист"))
                    create.performClick()
                    waitFor("Генератор плейлистов")
                    miniPlayer.assertDoesNotExist()
                    screenshot("SS14-without-mini-player")

                    val source = PlaybackSource.InApp(UUID.randomUUID(), audio.toURI(), cacheAllowed = false)
                    check(runBlocking { player.play(source) } is DomainResult.Success)
                    compose.waitUntil(15_000) { player.state.value.status == PlaybackStatus.PLAYING }
                    miniPlayer.assertIsDisplayed()
                    compose.onNodeWithText("По маршруту").performScrollTo().performClick()
                    compose.onNodeWithText("Добавить место").performScrollTo().assertIsDisplayed()
                    compose.onNodeWithText("Сгенерировать плейлист").assertIsDisplayed()
                    miniPlayer.assertIsDisplayed()
                    screenshot("SS14-with-mini-player")
                    compose.onNodeWithContentDescription(context.getString(R.string.playback_pause)).performClick()
                    compose.waitUntil(5_000) { player.state.value.status == PlaybackStatus.PAUSED }
                    compose.onNodeWithText(context.getString(R.string.playback_track)).performClick()
                    compose.onNodeWithTag("full-player").assertIsDisplayed()
                    miniPlayer.assertDoesNotExist()
                    compose.onNodeWithContentDescription(context.getString(R.string.full_player_collapse)).performClick()
                    compose.awaitActivityFocus()
                    pressBack()

                    val search = context.getString(PresentationR.string.home_search)
                    home.performScrollToNode(hasText(search))
                    compose.onNodeWithText(search).performClick()
                    waitFor(context.getString(PresentationR.string.search_title))
                    compose.onAllNodes(hasTestTag("home-mini-player")).assertCountEquals(1)
                    miniPlayer.assertIsDisplayed()
                    compose.onNodeWithText(context.getString(R.string.playback_track)).performClick()
                    compose.onNodeWithTag("full-player").assertIsDisplayed()
                    miniPlayer.assertDoesNotExist()
                } finally {
                    runBlocking { player.restore(previous.queue, previous.position) }
                    scenario.onActivity { it.playbackConnection.disconnect() }
                }
            }
        } finally {
            audio.delete()
        }
    }

    private fun waitFor(label: String) {
        compose.waitUntil(8_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(label).assertIsDisplayed()
    }
}

private fun screenshot(name: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val image = instrumentation.uiAutomation.takeScreenshot()
    if (image != null) {
        File(instrumentation.targetContext.cacheDir, "$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
