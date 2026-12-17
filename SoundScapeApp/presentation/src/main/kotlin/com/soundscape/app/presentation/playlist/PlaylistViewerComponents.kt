package com.soundscape.app.presentation.playlist

import android.icu.text.PluralRules
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.util.Locale

private val russianTrackCounts = PluralRules.forLocale(Locale.forLanguageTag("ru"))

@Composable
internal fun PlaylistIcon(
    icon: Int,
    description: String?,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    Icon(painterResource(icon), description, modifier.size(size), tint)
}

@Composable
fun PlaylistIconButton(
    icon: Int,
    description: String,
    click: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = SoundScapeTheme.colors.controlOutline,
    size: Dp = 22.dp,
    fill: Color = Color.Transparent,
    visualSize: Dp = 48.dp,
) {
    val colors = SoundScapeTheme.colors
    Box(modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(visualSize).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            PlaylistIcon(icon, description, if (enabled) tint else colors.outline, size = size)
        }
    }
}

@Composable
internal fun PlaylistSearch(
    query: String,
    actions: PlaylistViewerActions,
    showBack: Boolean,
    landscape: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = SoundScapeTheme.colors
    val label = stringResource(R.string.playlist_viewer_search)
    val shape = RoundedCornerShape(if (landscape) 9.dp else 22.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = if (showBack) 14.dp else 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showBack) {
            PlaylistIconButton(R.drawable.ic_ss03_chevron_left, stringResource(R.string.playlist_viewer_back),
                actions.back, fill = colors.surfaceAlt, tint = colors.text, visualSize = 44.dp)
        }
        Surface(Modifier.weight(1f), shape = shape, color = if (landscape) colors.surface else colors.surfaceAlt,
            border = if (landscape) BorderStroke(1.dp, colors.outline) else null) {
            BasicTextField(
                query, actions.query, enabled = enabled, singleLine = true,
                textStyle = SoundScapeTypography.bodyMedium.copy(color = colors.text),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.semantics { contentDescription = label },
                decorationBox = { input ->
                    Row(Modifier.fillMaxWidth().heightIn(min = if (landscape) 34.dp else 44.dp)
                        .padding(start = 13.dp, end = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PlaylistIcon(R.drawable.ic_search, null, colors.textMuted,
                            size = if (landscape) 17.dp else 20.dp)
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(label, color = if (enabled) colors.textMuted else colors.outline,
                                    style = SoundScapeTypography.bodyMedium)
                            }
                            input()
                        }
                    }
                },
            )
        }
    }
}

@Composable
internal fun PlaylistHeader(
    content: PlaylistViewerContent,
    owner: Boolean,
    layout: HomeLayout,
    cover: @Composable (Modifier) -> Unit,
) {
    val landscape = layout == HomeLayout.Landscape
    if (landscape) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val artwork = (maxWidth * 0.58f).coerceAtMost(156.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlaylistCover(Modifier.width(artwork), cover)
                Box(Modifier.weight(1f).padding(top = 4.dp)) {
                    PlaylistTitle(content, owner, layout)
                }
            }
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            PlaylistCover(Modifier.width(if (layout == HomeLayout.Tablet) 260.dp else 216.dp), cover)
            PlaylistTitle(content, owner, layout, Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun PlaylistCover(modifier: Modifier, cover: @Composable (Modifier) -> Unit) {
    val colors = SoundScapeTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.aspectRatio(1f).clip(shape).background(colors.primarySoft), contentAlignment = Alignment.Center) {
        PlaylistIcon(R.drawable.ic_list_music, null, colors.primary, size = 52.dp)
        cover(Modifier.matchParentSize())
    }
}

@Composable
private fun PlaylistTitle(
    content: PlaylistViewerContent,
    owner: Boolean,
    layout: HomeLayout,
    modifier: Modifier = Modifier,
) {
    val colors = SoundScapeTheme.colors
    val title = when (layout) {
        HomeLayout.Portrait -> SoundScapeTypography.headlineMedium.copy(fontSize = 23.sp, lineHeight = 30.sp)
        HomeLayout.Tablet -> SoundScapeTypography.headlineLarge.copy(fontSize = 30.sp)
        HomeLayout.Landscape -> SoundScapeTypography.titleMedium
    }
    val count = content.occurrences.size
    val author = when {
        owner -> stringResource(R.string.playlist_viewer_self)
        content.editorial -> stringResource(R.string.playlist_viewer_editorial)
        else -> content.author
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(content.title, Modifier.padding(vertical = if (layout == HomeLayout.Portrait) 3.dp else 0.dp),
            color = colors.text, style = title, textAlign = TextAlign.Center)
        author?.let {
            Text(it, Modifier.padding(top = 3.dp), color = colors.textMuted,
                style = SoundScapeTypography.bodySmall, textAlign = TextAlign.Center)
        }
        if (layout != HomeLayout.Landscape) content.description?.takeIf(String::isNotBlank)?.let {
            Text(it, Modifier.padding(start = 14.dp, end = 14.dp, top = 7.dp, bottom = 4.dp),
                color = if (layout == HomeLayout.Tablet) colors.text else colors.textMuted,
                style = SoundScapeTypography.bodyMedium, textAlign = TextAlign.Center)
        }
        Text(stringResource(playlistTrackCountLabel(count), count),
            color = colors.textMuted, style = SoundScapeTypography.bodySmall, textAlign = TextAlign.Center)
    }
}

private fun playlistTrackCountLabel(count: Int): Int = when (russianTrackCounts.select(count.toDouble())) {
    "one" -> R.string.playlist_viewer_count_one
    "few" -> R.string.playlist_viewer_count_few
    else -> R.string.playlist_viewer_count_many
}
