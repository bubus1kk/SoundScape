package com.soundscape.app.presentation.profile

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.presentation.R

@Composable
fun RecoveryScreen(model: RecoveryViewModel, exit: () -> Unit) {
    val form by model.state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val colors = SoundScapeTheme.colors
    BackHandler(onBack = exit)
    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        ProfileHeader(R.string.ss24_recovery_title, exit, compact = true)
        if (form.stage == RecoveryStage.Success) {
            RecoverySuccess(exit, Modifier.weight(1f))
            return@Column
        }
        key(form.stage) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                RecoveryHeading(form.stage)
                form.notice?.let { RecoveryMessage(it.label) }
                RecoveryContent(form, model)
                RecoveryButtons(form, model, exit) { focus.clearFocus() }
            }
        }
    }
}

@Composable
private fun RecoverySuccess(exit: () -> Unit, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            Modifier.fillMaxWidth().background(SoundScapeTheme.colors.surface, MaterialTheme.shapes.large)
                .padding(vertical = 24.dp, horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            RecoveryHeading(RecoveryStage.Success)
            SoundScapeButton(stringResource(R.string.recovery_login), exit, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun RecoveryHeading(stage: RecoveryStage) {
    val colors = SoundScapeTheme.colors
    val icon = when (stage) {
        RecoveryStage.Code -> R.drawable.ic_ss25_mail
        RecoveryStage.Success -> R.drawable.ic_circle_check
        RecoveryStage.Uncertain -> R.drawable.ic_alert
        else -> R.drawable.ic_lock
    }
    val (heading, description) = when (stage) {
        RecoveryStage.Email -> R.string.recovery_email_heading to R.string.recovery_email_description
        RecoveryStage.Code -> R.string.recovery_code_heading to R.string.recovery_neutral
        RecoveryStage.Password -> R.string.recovery_password_heading to R.string.recovery_password_length
        RecoveryStage.Success -> R.string.recovery_success to R.string.recovery_success_description
        RecoveryStage.Uncertain -> R.string.recovery_uncertain to R.string.recovery_uncertain_description
    }
    val centered = stage == RecoveryStage.Success
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        modifier = if (centered) Modifier.fillMaxWidth() else Modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(
            Modifier.size(56.dp).background(colors.primarySoft, MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), colors.primary)
        }
        Text(stringResource(heading), style = MaterialTheme.typography.headlineMedium,
            color = colors.text, textAlign = textAlign)
        Text(stringResource(description), style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted, textAlign = textAlign)
    }
}

@Composable
private fun RecoveryContent(form: RecoveryState, model: RecoveryViewModel) {
    when (form.stage) {
        RecoveryStage.Email -> RecoveryInput(
            RecoveryField.Email, form.email, form, { model.edit(RecoveryEdit.Email, it) },
        )
        RecoveryStage.Code -> {
            Text(form.email, style = MaterialTheme.typography.titleMedium, color = SoundScapeTheme.colors.text)
            Column(
                Modifier.fillMaxWidth().background(SoundScapeTheme.colors.surface, MaterialTheme.shapes.large)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.confirmation_label), color = SoundScapeTheme.colors.text)
                OtpField(form.code, !form.busy, form.notice == RecoveryNotice.InvalidCode) {
                    model.edit(RecoveryEdit.Code, it)
                }
            }
        }
        RecoveryStage.Password -> {
            RecoveryInput(
                RecoveryField.Password, form.password, form, { model.edit(RecoveryEdit.Password, it) },
                form.passwordVisible, { model.edit(RecoveryEdit.PasswordVisibility) },
            )
            RecoveryInput(
                RecoveryField.Repeated, form.repeated, form, { model.edit(RecoveryEdit.Repeated, it) },
                form.repeatedVisible, { model.edit(RecoveryEdit.RepeatedVisibility) },
            )
        }
        RecoveryStage.Success, RecoveryStage.Uncertain -> Unit
    }
}

@Composable
private fun RecoveryButtons(
    form: RecoveryState, model: RecoveryViewModel, exit: () -> Unit, clearFocus: () -> Unit,
) {
    val full = Modifier.fillMaxWidth()
    when (form.stage) {
        RecoveryStage.Email -> RecoverySendButton(form, model, clearFocus)
        RecoveryStage.Code -> {
            SoundScapeButton(
                stringResource(R.string.confirmation_confirm), { clearFocus(); model.verify() }, full,
                enabled = !form.busy && form.code.length == CODE_SIZE,
                loading = form.operation == RecoveryOperation.Verify,
                loadingText = stringResource(R.string.confirmation_checking),
            )
            RecoverySendButton(form, model, clearFocus)
        }
        RecoveryStage.Password -> SoundScapeButton(
            stringResource(R.string.recovery_save), { clearFocus(); model.save() }, full, enabled = !form.busy,
            loading = form.operation == RecoveryOperation.Save, loadingText = stringResource(R.string.recovery_saving),
        )
        RecoveryStage.Success -> Unit
        RecoveryStage.Uncertain -> {
            SoundScapeButton(stringResource(R.string.recovery_login), exit, full)
            TextButton({ model.editAddress() }, full) { Text(stringResource(R.string.recovery_restart)) }
        }
    }
    if (form.stage !in setOf(RecoveryStage.Success, RecoveryStage.Uncertain)) {
        TextButton(exit, full) { Text(stringResource(R.string.confirmation_login)) }
    }
}

@Composable
private fun RecoverySendButton(form: RecoveryState, model: RecoveryViewModel, clearFocus: () -> Unit) {
    val first = form.stage == RecoveryStage.Email
    val label = when {
        form.seconds > 0 -> stringResource(R.string.confirmation_timer, form.seconds)
        first -> stringResource(R.string.recovery_send)
        else -> stringResource(R.string.confirmation_resend)
    }
    SoundScapeButton(
        label, { clearFocus(); model.send() }, Modifier.fillMaxWidth(),
        if (first) SoundScapeButtonVariant.Primary else SoundScapeButtonVariant.Outlined,
        enabled = !form.busy && form.seconds == 0L,
        loading = form.operation == RecoveryOperation.Send, loadingText = stringResource(R.string.confirmation_sending),
    )
}

private enum class RecoveryField(val key: String, val tag: String, val label: Int) {
    Email("email", "RecoveryEmail", R.string.profile_email),
    Password("password", "RecoveryPassword", R.string.recovery_password_heading),
    Repeated("repeat_password", "RecoveryRepeated", R.string.registration_repeat),
}

@Composable
private fun RecoveryInput(
    field: RecoveryField, value: String, form: RecoveryState, edit: (String) -> Unit,
    visible: Boolean = false, toggle: (() -> Unit)? = null,
) {
    val colors = SoundScapeTheme.colors
    val type = MaterialTheme.typography
    val isEmail = field == RecoveryField.Email
    val label = stringResource(field.label)
    val message = form.fieldError?.takeIf { it.field == field.key }?.let { stringResource(it.label) }
    val keyboard = if (isEmail) KeyboardType.Email else KeyboardType.Password
    val transformation = if (isEmail || visible) VisualTransformation.None else PasswordVisualTransformation()
    val shape = MaterialTheme.shapes.large
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = type.labelLarge, color = colors.text)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).background(colors.surface, shape)
                .border(1.dp, if (message == null) colors.outline else colors.danger, shape)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(if (isEmail) R.drawable.ic_ss25_mail else R.drawable.ic_lock),
                null, Modifier.size(20.dp), colors.textMuted)
            BasicTextField(
                value, edit, Modifier.weight(1f).testTag(field.tag).semantics {
                    contentDescription = label
                    if (message != null) error(message)
                },
                readOnly = form.busy, singleLine = !isEmail, maxLines = if (isEmail) 2 else 1,
                textStyle = type.bodyMedium.copy(color = colors.text), cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                visualTransformation = transformation,
            )
            if (toggle != null) VisibilityButton(visible, toggle)
        }
        if (message != null) Text(message, color = colors.danger, style = type.bodySmall)
    }
}

private val DomainError.Validation.label: Int
    get() = when (reason) {
        "invalid_email" -> R.string.registration_email_error
        "too_short" -> R.string.recovery_password_length
        "weak_password" -> R.string.registration_policy
        "same_password" -> R.string.recovery_same_password
        "mismatch" -> R.string.registration_mismatch
        else -> R.string.recovery_required
    }

@Composable
private fun RecoveryMessage(@StringRes label: Int) {
    val colors = SoundScapeTheme.colors
    Row(
        Modifier.fillMaxWidth().background(colors.surface, MaterialTheme.shapes.large).padding(12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_alert), null, Modifier.size(20.dp), colors.danger)
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, color = colors.danger)
    }
}

private val RecoveryNotice.label: Int
    get() = when (this) {
        RecoveryNotice.Offline -> R.string.ss24_offline_body
        RecoveryNotice.Timeout -> R.string.recovery_timeout
        RecoveryNotice.Limited -> R.string.confirmation_limited
        RecoveryNotice.Failed -> R.string.recovery_failed
        RecoveryNotice.Expired -> R.string.recovery_expired
        RecoveryNotice.InvalidCode -> R.string.recovery_invalid_code
    }
