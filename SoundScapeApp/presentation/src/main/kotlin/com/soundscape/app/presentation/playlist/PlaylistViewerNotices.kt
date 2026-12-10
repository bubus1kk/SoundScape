package com.soundscape.app.presentation.playlist

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapePalettes
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout

private const val SKELETON_ACTIONS = 3
private val skeletonMetadataSizes = listOf(180.dp to 24.dp, 120.dp to 12.dp, 244.dp to 12.dp, 75.dp to 12.dp)
private val skeletonTrackWidths = listOf(162.dp, 182.dp, 202.dp, 162.dp)
private val atlasLightRefreshError = Color(0xFFFFF0EB)
private val atlasLightRefreshErrorText = Color(0xFF8A4237)

@Composable
internal fun PlaylistWithoutContent(
    state: PlaylistViewerState,
    layout: HomeLayout,
    offline: Boolean,
    actions: PlaylistViewerActions,
) {
    Column(Modifier.fillMaxSize()) {
        PlaylistSearch("", actions, showBack = layout == HomeLayout.Portrait, enabled = false)
        if (state.loading) {
            PlaylistLoading(layout)
        } else {
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when {
                        state.inaccessible -> PlaylistStatusCard(R.drawable.ic_ss03_lock_keyhole,
                            R.string.playlist_viewer_unavailable, R.string.playlist_viewer_unavailable_hint,
                            R.string.playlist_viewer_back, actions.back)
                        offline -> PlaylistStatusCard(R.drawable.ic_offline,
                            R.string.playlist_viewer_offline, R.string.playlist_viewer_offline_hint)
                        else -> PlaylistStatusCard(R.drawable.ic_cloud_off, R.string.playlist_viewer_load_failed,
                            R.string.playlist_viewer_retry_hint, R.string.playlist_viewer_retry, actions.retry)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistLoading(layout: HomeLayout) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(216.dp).background(colors.outline.copy(alpha = 0.4f), RoundedCornerShape(14.dp)))
        skeletonMetadataSizes.forEach { (width, height) ->
            Box(Modifier.widthIn(max = width).fillMaxWidth().height(height)
                .background(colors.outline.copy(alpha = 0.65f), RoundedCornerShape(4.dp)))
        }
        val panelShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
        Column(Modifier.fillMaxWidth().background(playlistTrackSurface(layout), panelShape)
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PlaylistToolbarSkeleton()
            Text(stringResource(R.string.playlist_viewer_tracks),
                Modifier.padding(top = 9.dp), color = colors.text, style = SoundScapeTypography.titleMedium)
            skeletonTrackWidths.forEach { width ->
                Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(start = 60.dp).size(width, 12.dp)
                        .background(colors.outline.copy(alpha = 0.55f), RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

@Composable
private fun PlaylistToolbarSkeleton() {
    val colors = SoundScapeTheme.colors
    Surface(shape = CircleShape, color = colors.surface, border = BorderStroke(1.dp, colors.outline)) {
        Row(Modifier.size(156.dp, 48.dp).padding(horizontal = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            repeat(SKELETON_ACTIONS) {
                Box(Modifier.size(38.dp).background(colors.outline.copy(alpha = 0.45f), CircleShape))
            }
        }
    }
}

@Composable
internal fun PlaylistRefreshStatus(state: PlaylistViewerState, offline: Boolean, retry: () -> Unit) {
    val colors = SoundScapeTheme.colors
    when {
        state.loading -> Row(Modifier.fillMaxWidth().heightIn(min = 39.dp).padding(start = 18.dp, top = 21.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            PlaylistIcon(R.drawable.ic_ss03_loader_circle, null, colors.textMuted, size = 17.dp)
            Text(stringResource(R.string.playlist_viewer_refreshing), style = SoundScapeTypography.bodySmall,
                color = colors.textMuted)
        }
        offline -> PlaylistStatusBanner(R.drawable.ic_offline, R.string.playlist_viewer_offline,
            R.string.playlist_viewer_offline_cached, colors.surfaceAlt, colors.primary)
        state.failure != null -> {
            val atlasLight = colors == SoundScapePalettes.AtlasLight
            val fill = if (atlasLight) atlasLightRefreshError else colors.danger.copy(alpha = 0.1f)
            val accent = if (atlasLight) atlasLightRefreshErrorText else colors.danger
            PlaylistStatusBanner(R.drawable.ic_alert, R.string.playlist_viewer_refresh_failed,
                R.string.playlist_viewer_retained, fill, accent, retry)
        }
    }
}

@Composable
private fun PlaylistStatusBanner(
    icon: Int, title: Int, subtitle: Int, fill: Color, accent: Color, retry: (() -> Unit)? = null,
) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)
        .background(fill, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        PlaylistIcon(icon, null, accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(title), color = accent, style = SoundScapeTypography.bodySmall)
            Text(stringResource(subtitle), color = colors.textMuted,
                style = SoundScapeTypography.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp))
        }
        retry?.let {
            PlaylistIconButton(R.drawable.ic_refresh_cw, stringResource(R.string.playlist_viewer_retry), it,
                tint = accent)
        }
    }
}

@Composable
internal fun PlaylistExternalNotice() {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().background(colors.surfaceAlt, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PlaylistIcon(R.drawable.ic_info, null, colors.primary)
        Text(stringResource(R.string.playlist_viewer_all_external), color = colors.textMuted,
            style = SoundScapeTypography.bodySmall)
    }
}

@Composable
internal fun PlaylistEmptyList(noResults: Boolean, owner: Boolean, actions: PlaylistViewerActions) {
    val colors = SoundScapeTheme.colors
    if (noResults) {
        Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(16.dp)).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            PlaylistIcon(R.drawable.ic_search, null, colors.textMuted)
            Text(stringResource(R.string.playlist_viewer_no_results), color = colors.text,
                style = SoundScapeTypography.titleMedium)
            TextButton(onClick = { actions.query("") }) { Text(stringResource(R.string.playlist_viewer_clear)) }
        }
    } else {
        PlaylistStatusCard(R.drawable.ic_list_music, R.string.playlist_viewer_no_tracks,
            if (owner) R.string.playlist_viewer_empty_own else R.string.playlist_viewer_empty_other,
            R.string.playlist_viewer_add_tracks.takeIf { owner }, actions.edit, compact = true)
    }
}

@Composable
private fun PlaylistStatusCard(
    icon: Int,
    title: Int,
    subtitle: Int,
    button: Int? = null,
    action: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val colors = SoundScapeTheme.colors
    Surface(Modifier.widthIn(max = 440.dp).fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = if (compact) colors.background else colors.surface) {
        val minHeight = if (compact) 0.dp else if (button == null) 232.dp else 288.dp
        Column(Modifier.heightIn(min = minHeight).padding(horizontal = 16.dp, vertical = if (compact) 12.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (compact) Arrangement.spacedBy(10.dp) else Arrangement.SpaceBetween) {
            Box(Modifier.size(if (compact) 48.dp else 60.dp).background(colors.primarySoft, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center) {
                PlaylistIcon(icon, null, colors.primary, size = 24.dp)
            }
            Text(stringResource(title), color = colors.text, style = SoundScapeTypography.titleMedium,
                textAlign = TextAlign.Center)
            Text(stringResource(subtitle), color = colors.textMuted, style = SoundScapeTypography.bodySmall,
                textAlign = TextAlign.Center)
            button?.let {
                Button(onClick = { action?.invoke() }, enabled = action != null,
                    modifier = Modifier.widthIn(min = 179.dp).heightIn(min = 42.dp), shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary, contentColor = colors.onPrimary,
                    ),
                ) {
                    Text(stringResource(it), style = SoundScapeTypography.labelLarge)
                }
            }
        }
    }
}
