package com.soundscape.app.presentation.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

@Composable
fun RegistrationScreen(
    model: RegistrationViewModel,
    back: () -> Unit,
    onConfirmation: ((PendingConfirmation) -> Unit)? = null,
) {
    val form by model.state.collectAsStateWithLifecycle()
    val colors = SoundScapeTheme.colors
    val exit = { model.clearForm(); back() }
    BackHandler(onBack = exit)
    LaunchedEffect(form.phase) {
        if (form.phase == RegistrationPhase.ConfirmationRequired && onConfirmation != null) {
            model.takeConfirmation()?.let(onConfirmation)
        }
    }
    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        Box(Modifier.fillMaxWidth().background(colors.surface, SoundScapeTopBarShape)
            .heightIn(min = 56.dp).padding(horizontal = 8.dp)) {
            IconButton(exit, Modifier.align(Alignment.CenterStart)) {
                Icon(painterResource(R.drawable.ic_ss03_chevron_left), stringResource(R.string.profile_back),
                    Modifier.size(20.dp), colors.text)
            }
            Text(stringResource(R.string.registration_title), Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.titleMedium, color = colors.text)
        }
        RegistrationContent(form, model, exit, onConfirmation != null)
    }
}

@Composable
private fun RegistrationContent(
    form: RegistrationState, model: RegistrationViewModel, exit: () -> Unit, canSend: Boolean,
) {
    val scroll = rememberScrollState()
    val focus = LocalFocusManager.current
    val submit = { focus.clearFocus(); model.submit(canSend) }
    val failed = form.phase in setOf(
        RegistrationPhase.NetworkError, RegistrationPhase.Failed, RegistrationPhase.RateLimited,
    )
    LaunchedEffect(form.phase) {
        if (failed || form.phase == RegistrationPhase.Invalid) scroll.scrollTo(0)
    }
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp)) {
        if (failed) {
            RegistrationFailure()
            Spacer(Modifier.height(24.dp))
        } else if (form.errors.isEmpty()) {
            RegistrationIntro()
        } else {
            Spacer(Modifier.height(12.dp))
        }
        RegistrationField.entries.forEach { field ->
            RegistrationInput(field, form, model, submit)
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(4.dp))
        RegistrationSubmit(form, submit)
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            Text(stringResource(R.string.registration_existing), style = MaterialTheme.typography.bodySmall,
                color = SoundScapeTheme.colors.textMuted)
            TextButton(exit) { Text(stringResource(R.string.profile_sign_in)) }
        }
    }
}

private val LoadingBackground = Color(0xFFA5B5CE)

@Composable
private fun RegistrationSubmit(form: RegistrationState, submit: () -> Unit) {
    if (form.phase == RegistrationPhase.Submitting) {
        AccountLoadingButton(stringResource(R.string.registration_loading))
    } else {
        SoundScapeButton(stringResource(R.string.registration_submit), submit,
            Modifier.fillMaxWidth(), enabled = !form.locked)
    }
}

@Composable
internal fun AccountLoadingButton(label: String) {
    Button(
        onClick = {}, enabled = false,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = LoadingBackground, disabledContentColor = Color.White,
        ),
    ) { Text(label) }
}

@Composable
private fun RegistrationIntro() {
    AccountBrand()
    val colors = SoundScapeTheme.colors
    val type = MaterialTheme.typography
    Text(stringResource(R.string.registration_heading), style = type.headlineMedium, color = colors.text)
    Spacer(Modifier.height(SoundScapeTheme.spacing.space24))
    Text(stringResource(R.string.registration_description), style = type.bodyMedium.copy(fontSize = 13.sp),
        color = colors.textMuted)
    Spacer(Modifier.height(24.dp))
}

@Composable
internal fun AccountBrand() {
    val colors = SoundScapeTheme.colors
    val type = MaterialTheme.typography
    Spacer(Modifier.height(24.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(colors.primarySoft, RoundedCornerShape(14.dp)), Alignment.Center) {
            Icon(painterResource(R.drawable.ic_ss25_music_2), null, Modifier.size(24.dp), colors.primary)
        }
        Column(Modifier.padding(start = 14.dp)) {
            Text(stringResource(R.string.registration_brand), style = type.titleMedium, color = colors.text)
            Text(stringResource(R.string.registration_tagline), style = type.bodySmall, color = colors.textMuted)
        }
    }
    Spacer(Modifier.height(40.dp))
}

@Composable
private fun RegistrationFailure() {
    val colors = SoundScapeTheme.colors
    val background = when {
        colors.background == Color(0xFFF5F7FC) -> Color(0xFFFCE9ED)
        else -> colors.danger.copy(alpha = 0.1f)
    }
    val icon = R.drawable.ic_alert
    val title = R.string.registration_failure
    val body = R.string.registration_retry
    Row(Modifier.fillMaxWidth().heightIn(min = 82.dp).background(background, RoundedCornerShape(14.dp))
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(20.dp), colors.danger)
        Column(Modifier.padding(start = 14.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.labelMedium, color = colors.text)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(body), style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                color = colors.textMuted)
        }
    }
}

@Composable
internal fun VisibilityButton(visible: Boolean, toggle: () -> Unit) {
    IconButton(toggle) {
        val icon = if (visible) R.drawable.ic_ss25_eye_off else R.drawable.ic_ss25_eye
        val label = if (visible) R.string.registration_hide else R.string.registration_show
        Icon(painterResource(icon), stringResource(label), Modifier.size(20.dp), SoundScapeTheme.colors.textMuted)
    }
}

private fun RegistrationState.valueFor(field: RegistrationField) = when (field) {
    RegistrationField.Email -> email
    RegistrationField.Password -> password
    RegistrationField.Repeat -> repeat
}

private enum class Input(val label: Int, val hint: Int, val icon: Int, val error: Int) {
    Email(R.string.profile_email, R.string.registration_email_hint, R.drawable.ic_ss25_mail,
        R.string.registration_email_error),
    Password(R.string.profile_password, R.string.registration_password_hint, R.drawable.ic_lock,
        R.string.registration_policy),
    Repeat(R.string.registration_repeat, R.string.registration_repeat_hint, R.drawable.ic_shield_check,
        R.string.registration_mismatch),
}

@Composable
private fun RegistrationInput(
    field: RegistrationField, form: RegistrationState, model: RegistrationViewModel, submit: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val input = Input.valueOf(field.name)
    val value = form.valueFor(field)
    val password = field == RegistrationField.Password
    val email = field == RegistrationField.Email
    val invalid = field in form.errors
    val message = stringResource(if (password && value.isEmpty()) R.string.registration_required else input.error)
    val label = stringResource(input.label)
    Text(label, style = MaterialTheme.typography.labelLarge, color = colors.text)
    Spacer(Modifier.height(8.dp))
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).background(colors.surface, shape)
        .border(1.dp, if (invalid) colors.danger else colors.outline, shape).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(input.icon), null, Modifier.size(20.dp), colors.textMuted)
        Spacer(Modifier.width(14.dp))
        BasicTextField(
            value, { model.edit(field, it) },
            Modifier.weight(1f).testTag(field.name).semantics {
                contentDescription = label
                if (invalid) error(message)
            },
            readOnly = form.locked, singleLine = !email, maxLines = if (email) 2 else 1,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.text),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (email) KeyboardType.Email else KeyboardType.Password,
                imeAction = if (field == RegistrationField.Repeat) ImeAction.Done else ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            visualTransformation = if (email || password && form.visible) VisualTransformation.None
                else PasswordVisualTransformation(),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(stringResource(input.hint), style = MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted.copy(alpha = 0.72f))
                    inner()
                }
            },
        )
        if (password) VisibilityButton(form.visible, model::toggleVisibility)
    }
    if (invalid) Text(message, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
        color = colors.danger)
}
