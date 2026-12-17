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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant

private const val DISABLED_ALPHA = 0.55f

@Composable
fun EmailConfirmationScreen(model: EmailConfirmation, exit: (ConfirmationExit) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val colors = SoundScapeTheme.colors
    val back = {
        exit(if (state.phase == ConfirmationPhase.Profile) ConfirmationExit.Finished else ConfirmationExit.Edit)
    }
    BackHandler(onBack = back)
    if (state.email.isEmpty()) {
        LaunchedEffect(Unit) {
            exit(if (state.phase == ConfirmationPhase.Done) ConfirmationExit.Finished else ConfirmationExit.Edit)
        }
    } else {
        Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
            Row(Modifier.fillMaxWidth().background(colors.surface, SoundScapeTopBarShape)
                .heightIn(min = 56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) {
                    Icon(painterResource(R.drawable.ic_ss03_chevron_left), stringResource(R.string.profile_back),
                        Modifier.size(20.dp), colors.text)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.confirmation_title), style = MaterialTheme.typography.titleMedium,
                        color = colors.text)
                }
                Spacer(Modifier.size(48.dp))
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                AccountBrand()
                Text(stringResource(R.string.confirmation_heading), style = MaterialTheme.typography.headlineMedium,
                    color = colors.text)
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.confirmation_description, state.email),
                    style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
                Spacer(Modifier.height(16.dp))
                CodeCard(state, model::edit)
                Spacer(Modifier.height(24.dp))
                ConfirmationActions(state, model, exit)
            }
        }
    }
}

@Composable
private fun ConfirmationActions(
    state: ConfirmationState, model: EmailConfirmation, exit: (ConfirmationExit) -> Unit,
) {
    val full = Modifier.fillMaxWidth()
    if (state.phase == ConfirmationPhase.Profile) {
        SoundScapeButton(stringResource(R.string.confirmation_retry), model::retryProfile, full)
    } else {
        SoundScapeButton(stringResource(R.string.confirmation_confirm), model::verify, full, enabled = state.ready,
            loading = state.phase == ConfirmationPhase.Checking,
            loadingText = stringResource(R.string.confirmation_checking))
        Spacer(Modifier.height(12.dp))
        val label = if (state.seconds > 0) stringResource(R.string.confirmation_timer, state.seconds)
            else stringResource(R.string.confirmation_resend)
        SoundScapeButton(label, model::resend, full, SoundScapeButtonVariant.Outlined,
            enabled = state.editable && state.seconds == 0L, loading = state.phase == ConfirmationPhase.Sending,
            loadingText = stringResource(R.string.confirmation_sending))
        TextButton({ exit(ConfirmationExit.Edit) }, full) { Text(stringResource(R.string.confirmation_edit)) }
        TextButton({ exit(ConfirmationExit.Login) }, full) { Text(stringResource(R.string.confirmation_login)) }
    }
}

@Composable
private fun CodeCard(state: ConfirmationState, edit: (String) -> Unit) {
    val colors = SoundScapeTheme.colors
    val message = when (state.phase) {
        ConfirmationPhase.Sent -> R.string.confirmation_sent
        ConfirmationPhase.Invalid -> R.string.confirmation_invalid
        ConfirmationPhase.Offline -> R.string.confirmation_offline
        ConfirmationPhase.Limited -> R.string.confirmation_limited
        ConfirmationPhase.Failed -> R.string.confirmation_failed
        ConfirmationPhase.Profile -> R.string.confirmation_profile
        else -> R.string.confirmation_ttl
    }
    val warning = message != R.string.confirmation_ttl && message != R.string.confirmation_sent
    Column(Modifier.fillMaxWidth().background(colors.surface, MaterialTheme.shapes.large)
        .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val tint = if (warning) colors.danger else colors.primary
        val background = if (warning) colors.danger.copy(alpha = 0.1f) else colors.primarySoft
        Box(Modifier.size(56.dp).background(background, MaterialTheme.shapes.medium), Alignment.Center) {
            val icon = if (warning) R.drawable.ic_alert else R.drawable.ic_ss25_mail
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint)
        }
        if (state.phase != ConfirmationPhase.Profile) {
            Text(stringResource(R.string.confirmation_label), style = MaterialTheme.typography.titleMedium,
                color = colors.text)
            OtpField(state.code, state.editable, state.phase == ConfirmationPhase.Invalid, edit)
        }
        Text(stringResource(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (warning) colors.danger else colors.textMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun OtpField(code: String, enabled: Boolean, invalid: Boolean, edit: (String) -> Unit) {
    val colors = SoundScapeTheme.colors
    var focused by remember { mutableStateOf(false) }
    val label = stringResource(R.string.confirmation_label)
    BasicTextField(
        value = code, onValueChange = edit, enabled = enabled, singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("Otp").onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        textStyle = MaterialTheme.typography.titleMedium.copy(color = Color.Transparent),
        cursorBrush = SolidColor(Color.Transparent),
    ) { input ->
        Box(contentAlignment = Alignment.CenterStart) {
            input()
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { }.alpha(if (enabled) 1f else DISABLED_ALPHA),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(CODE_SIZE) { index ->
                    val stroke = when {
                        invalid -> colors.danger
                        focused && code.length == index -> colors.primary
                        else -> colors.outline
                    }
                    Box(Modifier.weight(1f).heightIn(min = 52.dp).border(1.dp, stroke, MaterialTheme.shapes.small),
                        Alignment.Center) {
                        Text(code.getOrNull(index)?.toString().orEmpty(), color = colors.text,
                            style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
