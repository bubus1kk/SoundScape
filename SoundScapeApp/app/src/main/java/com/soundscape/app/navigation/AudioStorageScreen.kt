@file:Suppress("MagicNumber")

package com.soundscape.app.navigation
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.Inter
import com.soundscape.app.core.designsystem.ui.theme.Manrope
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.AudioCacheLimit
import com.soundscape.app.presentation.R as PresentationR

internal data class AudioStorageContent(
    val limit: AudioCacheLimit?,
    val reading: AudioStorageReading,
    val action: AudioStorageAction,
    val offline: Boolean,
    val currentPartial: Boolean,
) {
    val busy get() = action == AudioStorageAction.Clearing || action == AudioStorageAction.SavingLimit
}

internal data class AudioStorageActions(
    val back: () -> Unit,
    val limit: (AudioCacheLimit) -> Unit,
    val clear: () -> Unit,
    val refresh: () -> Unit,
    val downloads: () -> Unit,
)

@Composable
internal fun AudioStorageScreen(
    state: AudioStorageContent,
    actions: AudioStorageActions,
    export: @Composable () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val bytes = state.reading.bytes
    val limit = state.limit
    var confirming by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        StorageHeader(actions.back)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            when {
                state.reading.failed && bytes == null -> StorageReadError(actions.refresh)
                bytes == null || limit == null -> StorageLoading()
                else -> Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    StorageNotices(state, actions.refresh)
                    Spacer(Modifier.height(4.dp))
                    StorageHeading(R.string.ss30_cache_title)
                    Spacer(Modifier.height(17.dp))
                    CacheMetrics(bytes, limit, state.reading.tracks)
                    Spacer(Modifier.height(17.dp))
                    StorageHeading(R.string.ss30_limit)
                    Spacer(Modifier.height(8.dp))
                    LimitPicker(limit, state.busy, actions.limit)
                    Spacer(Modifier.height(14.dp))
                    CacheControls(state, bytes, retry = actions.clear) { confirming = true }
                    Spacer(Modifier.height(26.dp))
                    StorageHeading(R.string.ss30_downloads)
                    Spacer(Modifier.height(14.dp))
                    DownloadsCard(actions.downloads, export)
                }
            }
        }
    }

    if (confirming && bytes != null && bytes > 0) {
        ConfirmCacheClear(bytes, dismiss = { confirming = false }) {
            confirming = false
            actions.clear()
        }
    }
}

@Composable
private fun StorageHeader(back: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Row(
        Modifier.fillMaxWidth().background(colors.surface, SoundScapeTopBarShape)
            .heightIn(min = 56.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = back) {
            Icon(
                painterResource(PresentationR.drawable.ic_ss03_chevron_left),
                stringResource(R.string.offline_back), Modifier.size(23.dp), tint = colors.text,
            )
        }
        Text(
            stringResource(R.string.ss30_title), Modifier.weight(1f).padding(vertical = 8.dp),
            color = colors.text, fontFamily = Inter, fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(48.dp))
    }
}

@Composable
private fun CacheMetrics(bytes: Long, limit: AudioCacheLimit, tracks: Int) {
    val colors = SoundScapeTheme.colors
    val fraction = (bytes.toDouble() / limit.bytes).toFloat().coerceIn(0f, 1f)
    Column(
        Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(16.dp))
            .heightIn(min = 228.dp).padding(horizontal = 15.dp, vertical = 18.dp),
    ) {
        StorageText(stringResource(R.string.ss30_used))
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                storageSize(bytes), Modifier.weight(1f), color = colors.text, fontFamily = Manrope,
                fontSize = 27.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold,
            )
            StorageText(stringResource(R.string.ss30_of_limit, stringResource(limit.label())), size = 13)
        }
        Spacer(Modifier.height(15.dp))
        Box(
            Modifier.fillMaxWidth().height(11.dp).clip(RoundedCornerShape(6.dp))
                .background(colors.primarySoft)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) },
        ) {
            if (fraction > 0f) {
                Box(Modifier.fillMaxWidth(fraction).height(11.dp).background(colors.primary, RoundedCornerShape(6.dp)))
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            StorageIcon(PresentationR.drawable.ic_music, 19, colors.primary)
            StorageText(
                stringResource(R.string.ss30_offline_available),
                Modifier.weight(1f), size = 12,
                weight = FontWeight.Medium,
            )
            StorageText(pluralStringResource(R.plurals.ss30_tracks, tracks, tracks), size = 12, emphasized = true)
        }
        Spacer(Modifier.height(26.dp))
        StorageText(stringResource(R.string.ss30_offline_policy))
    }
}

@Composable
private fun LimitPicker(selected: AudioCacheLimit, busy: Boolean, change: (AudioCacheLimit) -> Unit) {
    val colors = SoundScapeTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(colors.surfaceAlt)
            .selectableGroup().padding(4.dp),
    ) {
        AudioCacheLimit.entries.forEach { limit ->
            val active = limit == selected
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.weight(1f).clip(shape).background(if (active) colors.surface else Color.Transparent)
                    .selectable(active, enabled = !busy, role = Role.RadioButton, onClick = {
                        if (!active) change(limit)
                    }).heightIn(min = 35.dp).padding(horizontal = 4.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(limit.label()), color = if (active) colors.primary else colors.textMuted,
                    fontFamily = Inter, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun CacheControls(state: AudioStorageContent, bytes: Long, retry: () -> Unit, confirm: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (bytes == 0L && state.action != AudioStorageAction.ClearFailed) {
            StorageMessage(
                PresentationR.drawable.ic_hard_drive, R.string.ss30_empty, R.string.ss30_empty_detail,
                background = colors.surface, minimumHeight = 92, iconSize = 24,
            )
        } else {
            StorageButton(
                if (state.action == AudioStorageAction.Clearing) R.string.ss30_clearing else R.string.ss30_clear,
                confirm, enabled = !state.busy && bytes > 0,
            )
            if (state.action == AudioStorageAction.ClearFailed) {
                StorageButton(R.string.ss30_clear_retry, retry, filled = true)
            }
            if (state.limit == AudioCacheLimit.MB_500 && state.action != AudioStorageAction.ClearFailed) {
                StorageMessage(
                    PresentationR.drawable.ic_info, body = R.string.ss30_eviction,
                    background = colors.primarySoft, minimumHeight = 57, iconSize = 18,
                )
            }
        }
    }
}

@Composable
private fun DownloadsCard(open: () -> Unit, export: @Composable () -> Unit) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(colors.surface)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open)
                .padding(start = 15.dp, top = 17.dp, end = 20.dp, bottom = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp).background(colors.surfaceAlt, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                StorageIcon(PresentationR.drawable.ic_download, 22, colors.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StorageText(stringResource(R.string.ss30_downloads_folder), size = 13, emphasized = true)
                StorageText(stringResource(R.string.ss30_downloads_subtitle))
            }
            StorageIcon(PresentationR.drawable.ic_external_link, 18, colors.textMuted)
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            HorizontalDivider(color = lerp(colors.outline, colors.surface, 0.55f))
            Spacer(Modifier.height(15.dp))
            StorageText(stringResource(R.string.ss30_downloads_detail))
            export()
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
internal fun StorageHeading(@StringRes title: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(title), modifier, color = SoundScapeTheme.colors.text,
        fontFamily = Manrope, fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun StorageText(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 11,
    emphasized: Boolean = false,
    weight: FontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
    align: TextAlign = TextAlign.Start,
) {
    val colors = SoundScapeTheme.colors
    Text(
        text, modifier, color = if (emphasized) colors.text else colors.textMuted,
        fontFamily = Inter, fontSize = size.sp, lineHeight = (size + 4).sp, fontWeight = weight, textAlign = align,
    )
}

@Composable
internal fun StorageIcon(@DrawableRes icon: Int, size: Int, tint: Color) {
    Icon(painterResource(icon), null, Modifier.size(size.dp), tint = tint)
}

@Composable
internal fun StorageButton(
    @StringRes label: Int,
    click: () -> Unit,
    filled: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = SoundScapeTheme.colors
    val shape = RoundedCornerShape(13.dp)
    val fill = when {
        danger -> colors.danger
        filled -> colors.primary
        else -> colors.surface
    }
    val foreground = when {
        !enabled -> colors.textMuted
        danger -> colors.surface
        filled -> colors.onPrimary
        else -> colors.primary
    }
    Box(
        Modifier.fillMaxWidth().clip(shape).background(fill)
            .then(if (filled || danger) Modifier else Modifier.border(1.dp, colors.outline, shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = click)
            .heightIn(min = 46.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(label), color = foreground, fontFamily = Inter, fontWeight = FontWeight.SemiBold,
            fontSize = 12.5.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
        )
    }
}

@StringRes
private fun AudioCacheLimit.label() = when (this) {
    AudioCacheLimit.MB_500 -> R.string.offline_cache_500
    AudioCacheLimit.GB_1 -> R.string.offline_cache_1000
    AudioCacheLimit.GB_2 -> R.string.offline_cache_2000
}
