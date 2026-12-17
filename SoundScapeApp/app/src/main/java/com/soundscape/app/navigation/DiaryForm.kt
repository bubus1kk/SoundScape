package com.soundscape.app.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.DiaryDraftInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R as Ui
import com.soundscape.app.presentation.editor.rememberTrackOrderState

@Composable
internal fun DiaryEditorMessage(message: Int, back: () -> Unit) {
    Column(Modifier.padding(18.dp)) {
        TextButton(onClick = back) { Text(stringResource(R.string.offline_back)) }
        Text(stringResource(message))
    }
}

@Composable
internal fun DiaryForm(
    form: DiaryFormState, actions: DiaryFormActions, status: DiaryFormStatus, count: Int,
    photo: @Composable (Int) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    var confirm by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val back = {
        if (!status.busy) {
            if (form.input(form.initial) != form.initial || form.removed.isNotEmpty()) {
                confirm = true
            } else actions.back()
        }
    }
    val order = rememberTrackOrderState()
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        Box(Modifier.fillMaxWidth().background(colors.surface, SoundScapeTopBarShape).height(56.dp),
            contentAlignment = Alignment.Center) {
            IconButton(back, Modifier.align(Alignment.CenterStart)) {
                Icon(painterResource(Ui.drawable.ic_ss03_chevron_left), stringResource(R.string.offline_back),
                    Modifier.size(24.dp), tint = colors.text)
            }
            Text(stringResource(if (status.editing) R.string.d18_edit else R.string.d18_new),
                style = MaterialTheme.typography.titleMedium, color = colors.text)
        }
        val attemptedPin = androidx.compose.runtime.remember(status.busy, status.cause) {
            form.pin to form.visibility
        }
        val changedPin = attemptedPin != (form.pin to form.visibility)
        val pinError = (status.cause as? DomainError.Validation)?.field == "pin"
        val current = if (pinError && changedPin) status.copy(error = false, cause = null) else status
        diaryNotice(form, current)?.let { notice ->
            Text(stringResource(notice), Modifier.padding(12.dp), color = colors.danger,
                style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.weight(1f).fillMaxWidth().then(order.viewport).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)) {
            DiaryFields(form)
            DiaryPhotos(form, count, actions.addPhoto, photo)
            DiaryMusic(form, status, order)
            DiaryOptions(form, status.offline)
            if (actions.delete != null) TextButton({ deleting = true }, enabled = !status.busy) {
                Text(stringResource(R.string.offline_delete), color = colors.danger)
            }
        }
        DiaryFooter(form, actions, status, order.active)
    }
    if (confirm || deleting) DiaryConfirm(deleting, {
        if (deleting) actions.delete?.invoke() else actions.back()
        deleting = false
        confirm = false
    }) { deleting = false; confirm = false }
}

internal fun diaryNotice(form: DiaryFormState, status: DiaryFormStatus): Int? {
    val cause = status.cause
    return when {
        status.conflict -> R.string.saved_diary_editor_conflict
        form.restrictedPin -> R.string.d18_pin_private
        status.offline || cause == DomainError.Network || cause == DomainError.Timeout -> R.string.d18_offline
        cause is DomainError.Validation -> form.validationNotice(cause.field)
        cause == DomainError.Unauthenticated || cause is DomainError.SessionUnavailable -> R.string.d18_session
        status.error -> R.string.offline_action_failed
        else -> null
    }
}

private fun DiaryFormState.validationNotice(field: String): Int? = when (field) {
    "pin" -> when {
        pin == null -> null
        visibility == Visibility.PRIVATE -> R.string.d18_pin_unavailable
        else -> R.string.d18_pin_private
    }
    "media", "photo" -> R.string.d18_photo_error
    else -> R.string.offline_action_failed
}

@Composable
private fun DiaryFooter(
    form: DiaryFormState, actions: DiaryFormActions, status: DiaryFormStatus, dragging: Boolean,
) {
    val colors = SoundScapeTheme.colors
    Box(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 18.dp, vertical = 12.dp)) {
        val local = status.saveLocally(form.valid)
        SoundScapeButton(stringResource(if (local) R.string.d18_draft else R.string.d18_save),
            { actions.save(local) }, Modifier.fillMaxWidth(), loading = status.busy,
            enabled = !status.busy && !dragging && (local || !form.restrictedPin) &&
                (form.valid || form.input(form.initial) != DiaryDraftInput()))
    }
}

@Composable
private fun DiaryConfirm(delete: Boolean, confirm: () -> Unit, close: () -> Unit) {
    AlertDialog(onDismissRequest = close,
        title = { Text(stringResource(if (delete) R.string.d18_delete else R.string.saved_diary_editor_leave)) },
        confirmButton = { TextButton(confirm) {
            Text(stringResource(if (delete) R.string.offline_delete else R.string.saved_diary_editor_discard))
        } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.device_cancel)) } })
}
