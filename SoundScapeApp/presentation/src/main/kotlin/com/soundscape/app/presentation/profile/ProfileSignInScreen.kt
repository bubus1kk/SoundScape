package com.soundscape.app.presentation.profile

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

@Composable
fun ProfileSignInScreen(form: SignInState, actions: SignInActions) {
    val colors = SoundScapeTheme.colors
    val scroll = rememberScrollState()
    val focus = LocalFocusManager.current
    val submit = { focus.clearFocus(); actions.submit() }
    val notice = signInNotice(form.phase)
    BackHandler(onBack = actions.back)
    LaunchedEffect(form.phase) {
        if (notice != null || form.phase == SignInPhase.InvalidFields) scroll.scrollTo(0)
    }
    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        ProfileHeader(R.string.ss24_title, actions.back, compact = true)
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp)) {
            if (notice == null) SignInIntro() else SignInStatus(notice, form.retrySeconds)
            SignInFields(form, actions, submit)
            Spacer(Modifier.height(48.dp))
            SignInFooter(form, actions, submit)
        }
    }
    if (form.recoveryNotice) {
        AlertDialog(
            onDismissRequest = actions.dismissRecovery,
            title = { Text(stringResource(R.string.ss24_recovery_title)) },
            text = { Text(stringResource(R.string.ss24_recovery_pending)) },
            confirmButton = {
                TextButton(actions.dismissRecovery) { Text(stringResource(R.string.ss24_acknowledge)) }
            },
        )
    }
}

@Composable
private fun SignInIntro() {
    val type = MaterialTheme.typography
    val colors = SoundScapeTheme.colors
    AccountBrand()
    Text(stringResource(R.string.ss24_heading), style = type.headlineMedium, color = colors.text)
    Spacer(Modifier.height(12.dp))
    Text(
        stringResource(R.string.ss24_description), Modifier.width(280.dp),
        style = type.bodyMedium.copy(fontSize = 13.sp), color = colors.textMuted,
    )
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun SignInFields(form: SignInState, actions: SignInActions, submit: () -> Unit) {
    val type = MaterialTheme.typography
    val colors = SoundScapeTheme.colors
    val emailLabel = stringResource(R.string.profile_email)
    val passwordLabel = stringResource(R.string.profile_password)
    val passwordFocus = remember { FocusRequester() }
    Text(emailLabel, style = type.labelLarge, color = colors.text)
    Spacer(Modifier.height(8.dp))
    val emailError = form.emailError?.let {
        stringResource(if (it == "required") R.string.ss24_required_email else R.string.ss24_invalid_email)
    }
    SignInInput(
        form, emailLabel, emailError, SignInField.Email, actions,
        KeyboardActions(onNext = { passwordFocus.requestFocus() }),
    )
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(passwordLabel, Modifier.weight(1f), style = type.labelLarge, color = colors.text)
        TextButton(actions.recover, enabled = !form.busy) { Text(stringResource(R.string.ss24_recover)) }
    }
    val error = if (form.passwordError) stringResource(R.string.registration_required) else null
    SignInInput(
        form, passwordLabel, error, SignInField.Password, actions,
        KeyboardActions(onDone = { submit() }), Modifier.focusRequester(passwordFocus),
    )
}

private enum class SignInField(
    val tag: String, val hint: Int, val icon: Int, val keyboard: KeyboardType, val ime: ImeAction, val maxLines: Int,
) {
    Email("SignInEmail", R.string.registration_email_hint, R.drawable.ic_ss25_mail,
        KeyboardType.Email, ImeAction.Next, 2),
    Password("SignInPassword", R.string.registration_password_hint, R.drawable.ic_lock,
        KeyboardType.Password, ImeAction.Done, 1),
}

@Composable
private fun SignInInput(
    form: SignInState, label: String, message: String?, field: SignInField,
    actions: SignInActions, keyboardActions: KeyboardActions, modifier: Modifier = Modifier,
) {
    val colors = SoundScapeTheme.colors
    val type = MaterialTheme.typography
    val shape = RoundedCornerShape(16.dp)
    val isPassword = field == SignInField.Password
    val value = if (isPassword) form.password else form.email
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).background(colors.surface, shape)
            .border(1.dp, if (message == null) colors.outline else colors.danger, shape)
            .padding(start = 14.dp, end = if (isPassword) 4.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(field.icon), null, Modifier.size(20.dp), colors.textMuted)
        Spacer(Modifier.width(14.dp))
        BasicTextField(
            value, if (isPassword) actions.editPassword else actions.editEmail,
            modifier.weight(1f).testTag(field.tag).semantics {
                contentDescription = label
                if (message != null) error(message)
            },
            readOnly = form.busy, singleLine = isPassword, maxLines = field.maxLines,
            textStyle = type.bodyMedium.copy(color = colors.text),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(keyboardType = field.keyboard, imeAction = field.ime),
            keyboardActions = keyboardActions,
            visualTransformation = if (isPassword && !form.passwordVisible) PasswordVisualTransformation()
                else VisualTransformation.None,
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(stringResource(field.hint), style = type.bodyMedium,
                        color = colors.textMuted)
                    inner()
                }
            },
        )
        if (isPassword) VisibilityButton(form.passwordVisible, actions.togglePassword)
    }
    if (message != null) {
        Text(message, Modifier.padding(top = 4.dp), color = colors.danger, style = type.bodySmall)
    }
}

@Composable
private fun SignInFooter(form: SignInState, actions: SignInActions, submit: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val loading = form.phase == SignInPhase.SigningIn
    val confirmation = form.phase == SignInPhase.EmailNotConfirmed
    if (loading) {
        AccountLoadingButton(stringResource(R.string.ss24_loading))
    } else {
        val label = if (confirmation) R.string.ss24_confirm else R.string.profile_sign_in
        SoundScapeButton(
            stringResource(label), if (confirmation) actions.confirm else submit, Modifier.fillMaxWidth(),
            enabled = !form.busy && form.retrySeconds == 0L,
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.ss24_no_account), style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted)
        TextButton(actions.register, enabled = !form.busy) { Text(stringResource(R.string.registration_link)) }
    }
    HorizontalDivider(color = colors.outline)
    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TextButton(actions.back) { Text(stringResource(R.string.ss24_guest)) }
        Text(
            stringResource(R.string.ss24_guest_description), Modifier.width(256.dp),
            color = colors.textMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        )
    }
}

private data class SignInNotice(
    @param:StringRes val title: Int, @param:StringRes val body: Int,
    @param:DrawableRes val icon: Int = R.drawable.ic_alert, val danger: Boolean = false,
)

private fun signInNotice(phase: SignInPhase): SignInNotice? = when (phase) {
    SignInPhase.InvalidCredentials -> SignInNotice(R.string.ss24_failed, R.string.ss24_invalid, danger = true)
    SignInPhase.EmailNotConfirmed -> SignInNotice(R.string.ss24_unconfirmed, R.string.ss24_unconfirmed_body,
        R.drawable.ic_ss25_mail)
    SignInPhase.Offline -> SignInNotice(R.string.ss24_offline, R.string.ss24_offline_body, R.drawable.ic_offline)
    SignInPhase.TimedOut -> SignInNotice(R.string.ss24_timeout, R.string.ss24_retry, R.drawable.ic_clock)
    SignInPhase.Expired -> SignInNotice(R.string.ss24_expired, R.string.ss24_expired_body, R.drawable.ic_clock)
    SignInPhase.Revoked -> SignInNotice(R.string.ss24_revoked, R.string.ss24_expired_body, R.drawable.ic_clock)
    SignInPhase.RateLimited -> SignInNotice(R.string.ss24_limit, R.string.ss24_limit_body, R.drawable.ic_clock)
    SignInPhase.ProfileUnavailable -> SignInNotice(R.string.ss24_profile, R.string.ss24_retry, danger = true)
    SignInPhase.Failed -> SignInNotice(R.string.ss24_failed, R.string.ss24_retry, danger = true)
    else -> null
}

@Composable
private fun SignInStatus(notice: SignInNotice, retrySeconds: Long) {
    val colors = SoundScapeTheme.colors
    val background = if (notice.danger) colors.danger.copy(alpha = 0.1f).compositeOver(colors.surface)
        else colors.primarySoft
    val tint = if (notice.danger) colors.danger else colors.primary
    Row(
        Modifier.padding(top = 12.dp, bottom = 24.dp).fillMaxWidth().heightIn(min = 68.dp)
            .background(background, RoundedCornerShape(14.dp)).padding(14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(notice.icon), null, Modifier.size(20.dp), tint)
        Column(Modifier.padding(start = 14.dp)) {
            Text(stringResource(notice.title), style = MaterialTheme.typography.labelLarge, color = colors.text)
            val detail = if (retrySeconds > 0) stringResource(R.string.ss24_limit_seconds, retrySeconds)
                else stringResource(notice.body)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
    }
}
