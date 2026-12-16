@file:Suppress("MagicNumber")

package com.soundscape.app.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.Inter
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import java.text.NumberFormat
import com.soundscape.app.presentation.R as PresentationR

@Composable
internal fun StorageNotices(state: AudioStorageContent, refresh: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val hasOperationNotice = state.action in setOf(
        AudioStorageAction.PendingClear, AudioStorageAction.Cleared,
        AudioStorageAction.ClearFailed, AudioStorageAction.LimitFailed,
    )
    val partial = state.currentPartial && state.reading.bytes != 0L
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StorageOperationNotice(state.action)
        if (state.reading.failed) {
            StorageMessage(
                PresentationR.drawable.ic_alert, R.string.ss30_stale, R.string.ss30_stale_detail,
                background = lerp(colors.surface, colors.danger, 0.12f), tint = colors.danger, click = refresh,
            )
        }
        if (state.offline) {
            val empty = state.reading.bytes == 0L
            StorageMessage(
                PresentationR.drawable.ic_offline,
                if (empty) R.string.ss30_offline_empty else R.string.ss30_offline,
                if (empty) R.string.ss30_offline_empty_detail else R.string.ss30_offline_policy,
            )
        }
        if (partial) {
            StorageMessage(PresentationR.drawable.ic_info, R.string.ss30_partial, R.string.ss30_partial_detail)
        }
    }
    if (listOf(hasOperationNotice, state.reading.failed, state.offline, partial).any { it }) {
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun StorageOperationNotice(action: AudioStorageAction) {
    val colors = SoundScapeTheme.colors
    val error = lerp(colors.surface, colors.danger, 0.12f)
    when (action) {
        AudioStorageAction.PendingClear -> StorageMessage(
            PresentationR.drawable.ic_info, body = R.string.offline_clear_pending,
        )
        AudioStorageAction.Cleared -> StorageMessage(
            PresentationR.drawable.ic_circle_check, R.string.ss30_cleared, R.string.ss30_cleared_detail,
        )
        AudioStorageAction.ClearFailed -> StorageMessage(
            PresentationR.drawable.ic_alert, R.string.ss30_clear_failed, R.string.ss30_clear_failed_detail,
            background = error, tint = colors.danger,
        )
        AudioStorageAction.LimitFailed -> StorageMessage(
            PresentationR.drawable.ic_alert, body = R.string.offline_action_failed,
            background = error, tint = colors.danger,
        )
        else -> Unit
    }
}

@Composable
internal fun StorageMessage(
    @DrawableRes icon: Int,
    @StringRes title: Int? = null,
    @StringRes body: Int,
    background: Color = SoundScapeTheme.colors.primarySoft,
    tint: Color = SoundScapeTheme.colors.primary,
    minimumHeight: Int = 80,
    iconSize: Int = 21,
    click: (() -> Unit)? = null,
) {
    val retry = stringResource(R.string.ss30_retry)
    val action = if (click == null) Modifier else Modifier.clickable(
        onClickLabel = retry, role = Role.Button, onClick = click,
    )
    Row(
        Modifier.fillMaxWidth().background(background, RoundedCornerShape(14.dp)).then(action)
            .heightIn(min = minimumHeight.dp).padding(horizontal = 12.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        StorageIcon(icon, iconSize, tint)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            title?.let { StorageText(stringResource(it), size = 12, emphasized = true) }
            StorageText(stringResource(body))
        }
    }
}

@Composable
internal fun StorageReadError(refresh: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Box(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 29.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 335.dp).fillMaxWidth()
                .background(colors.surface, RoundedCornerShape(20.dp)).padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(70.dp).background(colors.primarySoft, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                StorageIcon(PresentationR.drawable.ic_alert, 26, colors.primary)
            }
            Spacer(Modifier.height(27.dp))
            StorageHeading(R.string.ss30_read_failed)
            Spacer(Modifier.height(32.dp))
            StorageText(stringResource(R.string.ss30_read_failed_detail), size = 12, align = TextAlign.Center)
            Spacer(Modifier.height(30.dp))
            StorageButton(R.string.ss30_retry, refresh, filled = true)
        }
    }
}

@Composable
internal fun StorageLoading() {
    val colors = SoundScapeTheme.colors
    Column(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 43.dp).padding(start = 4.dp, end = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.ss30_loading), Modifier.weight(1f), color = colors.text,
                fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            )
            StorageIcon(PresentationR.drawable.ic_ss03_loader_circle, 21, colors.primary)
        }
        LoadingCard(233, 0.58f)
        LoadingCard(70, 0.54f)
        LoadingCard(96, 0.51f)
        LoadingCard(120, 0.47f)
    }
}

@Composable
private fun LoadingCard(height: Int, titleFraction: Float) {
    val colors = SoundScapeTheme.colors
    Column(
        Modifier.fillMaxWidth().height(height.dp).background(colors.surface, RoundedCornerShape(16.dp))
            .padding(start = 17.dp, end = 17.dp, top = 17.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(
            Modifier.fillMaxWidth(titleFraction).height(16.dp).background(colors.primarySoft, RoundedCornerShape(7.dp)),
        )
        Spacer(Modifier.fillMaxWidth(0.84f).height(12.dp).background(colors.surfaceAlt, RoundedCornerShape(6.dp)))
        if (height > 70) {
            Spacer(Modifier.fillMaxWidth(0.94f).height(20.dp).background(colors.surfaceAlt, RoundedCornerShape(8.dp)))
        }
    }
}

@Composable
internal fun storageSize(bytes: Long): String {
    val unit = when {
        bytes >= 1_000_000_000L -> 1_000_000_000L to R.string.ss30_size_gb
        bytes >= 1_000_000L -> 1_000_000L to R.string.ss30_size_mb
        bytes >= 1_000L -> 1_000L to R.string.ss30_size_kb
        bytes > 0L -> 1L to R.string.ss30_size_b
        else -> return stringResource(R.string.ss30_zero_size)
    }
    val locale = LocalConfiguration.current.locales[0]
    val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 }
    return stringResource(unit.second, number.format(bytes.toDouble() / unit.first))
}

@Composable
internal fun ConfirmCacheClear(bytes: Long, dismiss: () -> Unit, confirm: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.let {
                it.setDimAmount(0f)
                WindowCompat.getInsetsController(it, view).apply {
                    isAppearanceLightStatusBars = colors.background.luminance() > 0.5f
                    isAppearanceLightNavigationBars = colors.surface.luminance() > 0.5f
                }
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = dismiss)
                    .padding(top = 56.dp).background(colors.text.copy(alpha = 0.22f)),
            )
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(topStart = 21.dp, topEnd = 21.dp))
                    .navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 22.dp),
            ) {
                Spacer(
                    Modifier.align(Alignment.CenterHorizontally).width(38.dp).height(4.dp)
                        .background(colors.outline, RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.height(16.dp))
                StorageHeading(R.string.ss30_confirm)
                Spacer(Modifier.height(33.dp))
                StorageText(stringResource(R.string.ss30_confirm_detail, storageSize(bytes)), size = 12)
                Spacer(Modifier.height(22.dp))
                StorageMessage(
                    PresentationR.drawable.ic_shield_check, body = R.string.ss30_confirm_downloads,
                    minimumHeight = 65,
                )
                Spacer(Modifier.height(46.dp))
                StorageButton(R.string.ss30_confirm_clear, confirm, danger = true)
                Spacer(Modifier.height(10.dp))
                StorageButton(R.string.ss30_cancel, dismiss)
            }
        }
    }
}
