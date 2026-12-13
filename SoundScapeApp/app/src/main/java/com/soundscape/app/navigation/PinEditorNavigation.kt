package com.soundscape.app.navigation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MAX_PIN_PHOTOS
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.editor.EditorPhase
import com.soundscape.app.presentation.editor.EditorTrackPicker
import com.soundscape.app.presentation.editor.PinEditorActions
import com.soundscape.app.presentation.editor.PinEditorScreen
import com.soundscape.app.presentation.editor.PinEditorScreenState
import com.soundscape.app.presentation.editor.PinVisibilityOption
import java.util.UUID
import kotlinx.coroutines.flow.Flow

internal const val PIN_EDITOR_ROUTE = "pin-editor?pinId={pinId}&editing={editing}&lat={lat}&lon={lon}"
internal const val PIN_EDITOR_SAVED = "pinEditorSaved"

internal fun pinEditorRoute(id: UUID, editing: Boolean) = "pin-editor?pinId=$id&editing=$editing"

internal fun pinEditorRoute(point: GeoPoint) = "pin-editor?lat=${point.latitude}&lon=${point.longitude}"

internal fun NavGraphBuilder.installPinEditor(
    controller: NavHostController, offline: Flow<Boolean>?, loader: ImageLoader?,
) {
    val arguments = listOf("pinId", "lat", "lon").map {
        navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null }
    } + navArgument("editing") { type = NavType.BoolType; defaultValue = false }
    composable(PIN_EDITOR_ROUTE, arguments = arguments) { entry ->
        PinEditorDestination(controller, entry, offline, loader)
    }
}

@Composable
private fun PinEditorDestination(
    controller: NavHostController, entry: NavBackStackEntry, offline: Flow<Boolean>?, loader: ImageLoader?,
    model: PinEditorViewModel = hiltViewModel(),
) {
    val state by model.state.collectAsStateWithLifecycle()
    val owner by model.account.collectAsStateWithLifecycle()
    val identity by model.signIn.collectAsStateWithLifecycle()
    val visible = state.takeIf { it.owner == null || it.owner == EditorSession(
        owner ?: return@takeIf false, identity ?: return@takeIf false,
    ) } ?: PinEditorState()
    val disconnected = offline?.collectAsStateWithLifecycle(initialValue = false)?.value == true
    val point by entry.coordinatePickerResults().collectAsStateWithLifecycle()
    LaunchedEffect(point, visible.editable) {
        if (point != null && visible.editable) entry.takeCoordinatePickerResult()?.let { selected ->
            model.change { it.copy(coordinates = selected) }
        }
    }
    LaunchedEffect(visible.completed) {
        if (visible.completed && controller.currentBackStackEntry == entry) {
            controller.previousBackStackEntry?.savedStateHandle?.set(PIN_EDITOR_SAVED, true)
            controller.popBackStack()
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        PinEditorContent(visible, disconnected, model, loader,
            close = { if (controller.currentBackStackEntry == entry) controller.popBackStack() },
            coordinates = { controller.openCoordinatePicker(visible.input.coordinates) },
            signIn = { controller.openProfileRoute(ProfileNavigation.SignIn) })
    }
}

private enum class PinPanel { Tracks, Visibility, Exit }

@Composable
private fun PinEditorContent(
    state: PinEditorState, offline: Boolean, model: PinEditorViewModel, loader: ImageLoader?,
    close: () -> Unit, coordinates: () -> Unit, signIn: () -> Unit,
) {
    var panel by rememberSaveable(state.owner?.identity?.toString()) { mutableStateOf<PinPanel?>(null) }
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PIN_PHOTOS + 1),
    ) { if (it.isNotEmpty()) model.addPhotos(it) }
    val back = {
        when {
            state.phase == EditorPhase.Saving -> Unit
            state.dirty && state.editable -> panel = PinPanel.Exit
            else -> close()
        }
    }
    BackHandler(onBack = back)
    val date = pinDatePicker(state.input.visitDate) { value -> model.change { it.copy(visitDate = value) } }
    val actions = PinEditorActions(back, model::change, coordinates, date,
        { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        { panel = PinPanel.Tracks }, { panel = PinPanel.Visibility }, model::submit,
        { if (state.operation != null) model.retry() else model.reload() }, signIn)
    PinEditorScreen(PinEditorScreenState(state.input, state.phase, model.editing || state.revision != null,
        state.editable, offline,
        state.tracks, state.error?.pinMessage()), actions) { reference, modifier ->
        val local by produceState<java.io.File?>(null, state.owner, state.draft, reference) {
            value = model.preview(state.draft, reference)
        }
        if (loader != null) AsyncImage(local ?: state.photos[reference], null, loader, modifier,
            contentScale = ContentScale.Crop)
    }
    PinEditorPanels(panel, state, model, offline, { panel = null }, close)
}

@Composable
private fun PinEditorPanels(
    panel: PinPanel?, state: PinEditorState, model: PinEditorViewModel, offline: Boolean,
    dismiss: () -> Unit, close: () -> Unit,
) {
    when (panel) {
        PinPanel.Tracks -> PinTrackPanel(state, model, offline, dismiss)
        PinPanel.Visibility -> PinVisibilityPanel(state.input.visibility, dismiss) { value ->
            model.change { it.copy(visibility = value) }
            dismiss()
        }
        PinPanel.Exit -> PinExitDialog(dismiss, { dismiss(); model.leave(true, close) },
            { dismiss(); model.leave(false, close) })
        null -> if (state.phase == EditorPhase.Conflict) PinConflictDialog(model, state.error)
    }
}

@Composable
private fun PinTrackPanel(state: PinEditorState, model: PinEditorViewModel, offline: Boolean, dismiss: () -> Unit) {
    val search: PlaylistEditorSearch = hiltViewModel()
    val result by search.state.collectAsStateWithLifecycle()
    LaunchedEffect(search, state.owner) { search.query("", browse = true) }
    EditorTrackPicker(result, state.input.trackIds, offline, { search.query(it, browse = true) }, model::add,
        search::more, retry = { search.query(result.query, browse = true) }, close = dismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PinVisibilityPanel(selected: Visibility, dismiss: () -> Unit, choose: (Visibility) -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.playlist_editor_visibility))
            val options = listOf(Visibility.PUBLIC, Visibility.UNLISTED, Visibility.PRIVATE)
            options.forEach { option ->
                PinVisibilityOption(option, true, checked = option == selected) { choose(option) }
            }
        }
    }
}

@Composable
private fun PinExitDialog(dismiss: () -> Unit, keep: () -> Unit, discard: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.pin_exit)) },
        confirmButton = { TextButton(keep) { Text(stringResource(R.string.pin_exit_keep)) } },
        dismissButton = {
            Column {
                TextButton(discard) { Text(stringResource(R.string.pin_exit_discard)) }
                TextButton(dismiss) { Text(stringResource(R.string.pin_exit_continue)) }
            }
        })
}

@Composable
private fun PinConflictDialog(model: PinEditorViewModel, error: DomainError?) {
    var later by rememberSaveable { mutableStateOf(false) }
    if (!later) {
        AlertDialog(onDismissRequest = { later = true }, title = { Text(stringResource(R.string.pin_conflict)) },
            text = error?.let { { Text(stringResource(it.pinMessage())) } },
            confirmButton = {
                TextButton({ model.resolve(true) }) { Text(stringResource(R.string.pin_conflict_local)) }
            },
            dismissButton = {
                TextButton({ model.resolve(false) }) { Text(stringResource(R.string.pin_conflict_remote)) }
            })
    }
}

private fun DomainError.pinMessage() = when ((this as? DomainError.Validation)?.field) {
    "title" -> R.string.pin_title_required
    "coordinates" -> R.string.pin_coordinates
    "trackIds" -> R.string.pin_music_required
    "photos" -> R.string.pin_photos_limit
    "photo" -> R.string.pin_photo_failed
    else -> R.string.pin_save_failed
}
