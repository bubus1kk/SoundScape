package com.soundscape.app.presentation.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

internal enum class LibraryNotice(val icon: Int, val title: Int, val description: Int, val action: Int? = null) {
    Guest(
        R.drawable.ic_library, R.string.library_guest_title,
        R.string.library_guest_description, R.string.library_sign_in,
    ),
    Error(
        R.drawable.ic_cloud_off, R.string.library_load_error,
        R.string.library_load_error_description, R.string.settings_retry,
    ),
    Offline(R.drawable.ic_offline, R.string.home_no_connection, R.string.library_offline_description),
    Empty(R.drawable.ic_list_music, R.string.library_empty, R.string.library_empty_description),
    Playlists(R.drawable.ic_list_music, R.string.library_empty_playlists, R.string.library_empty_section_description),
    Favorites(R.drawable.ic_heart, R.string.library_empty_favorites, R.string.library_empty_section_description),
    Journeys(R.drawable.ic_route, R.string.library_empty_journeys, R.string.library_empty_section_description);

    companion object {
        fun forState(filter: LibraryFilter, offline: Boolean, failed: Boolean) = when {
            offline -> Offline
            failed -> Error
            else -> when (filter) {
                LibraryFilter.All -> Empty
                LibraryFilter.Playlists -> Playlists
                LibraryFilter.Favorites -> Favorites
                LibraryFilter.Journeys -> Journeys
            }
        }
    }
}

@Composable
internal fun LibraryCenteredNotice(notice: LibraryNotice, action: () -> Unit, modifier: Modifier) {
    val colors = SoundScapeTheme.colors
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(Modifier.libraryNoticeWidth(), shape = RoundedCornerShape(16.dp), color = colors.surface) {
            val guest = notice == LibraryNotice.Guest
            Column(
                Modifier.padding(horizontal = 24.dp, vertical = if (guest) 20.dp else 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Box(
                    Modifier.size(if (guest) 64.dp else 60.dp)
                        .clip(RoundedCornerShape(18.dp)).background(colors.primarySoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(notice.icon), null, Modifier.size(24.dp), tint = colors.primary)
                }
                Text(stringResource(notice.title), color = colors.text, style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center)
                Text(stringResource(notice.description), color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                notice.action?.let {
                    val width = if (guest) Modifier.widthIn(max = 275.dp).fillMaxWidth()
                    else Modifier.widthIn(min = 164.dp)
                    SoundScapeButton(stringResource(it), action, width.heightIn(min = 40.dp),
                        shape = RoundedCornerShape(10.dp), compact = true)
                }
            }
        }
    }
}

@Composable
internal fun LibraryStatusBanner(offline: Boolean, failed: Boolean, retry: () -> Unit) {
    val colors = SoundScapeTheme.colors
    if (!offline && !failed) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = colors.textMuted, strokeWidth = 2.dp)
            Text(stringResource(R.string.library_loading), color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    val tint = if (offline) colors.primary else colors.danger
    val background = if (offline) colors.surfaceAlt else colors.danger.copy(alpha = 0.08f)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(background).heightIn(min = 64.dp)
        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(if (offline) R.drawable.ic_offline else R.drawable.ic_alert),
            null, Modifier.size(22.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(stringResource(if (offline) R.string.home_no_connection else R.string.library_refresh_error),
                color = if (offline) colors.text else tint, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(if (offline) R.string.library_offline_retained else R.string.library_retained),
                color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
        }
        if (!offline) LibraryIconButton(R.drawable.ic_refresh_cw, stringResource(R.string.settings_retry), retry)
    }
}
