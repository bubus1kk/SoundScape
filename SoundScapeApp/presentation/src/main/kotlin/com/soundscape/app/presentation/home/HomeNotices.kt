package com.soundscape.app.presentation.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

@Composable
internal fun HomeMusicNotice(title: Int, icon: Int, body: Int? = null) {
    val colors = SoundScapeTheme.colors
    Surface(color = colors.surfaceAlt, contentColor = colors.text, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (body == null) 64.dp else 104.dp).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(color = colors.primarySoft, shape = RoundedCornerShape(12.dp)) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(icon), null, Modifier.size(22.dp), tint = colors.primary)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
                if (body != null) Text(stringResource(body), color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun HomeRefreshNotice(offline: Boolean, retry: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(color = colors.surfaceAlt, contentColor = colors.text, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(if (offline) R.drawable.ic_offline else R.drawable.ic_alert),
                null, Modifier.size(22.dp), tint = if (offline) colors.textMuted else colors.danger)
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (offline) R.string.home_no_connection else R.string.home_section_error),
                    style = MaterialTheme.typography.labelMedium)
                val supporting = if (offline) R.string.home_music_available_offline
                else R.string.home_music_from_cache
                HomeSectionCaption(stringResource(supporting))
            }
            if (!offline) TextButton(onClick = retry) { Text(stringResource(R.string.settings_retry)) }
        }
    }
}

@Composable
internal fun HomeFeedFailure(offline: Boolean, retry: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(Modifier.widthIn(max = 361.dp).fillMaxWidth(), color = colors.surface,
            contentColor = colors.text, shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(color = colors.primarySoft, shape = RoundedCornerShape(20.dp)) {
                    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(if (offline) R.drawable.ic_offline else R.drawable.ic_cloud_off),
                            null, Modifier.size(24.dp), tint = colors.primary)
                    }
                }
                Text(stringResource(if (offline) R.string.home_connect_to_load else R.string.home_feed_failed),
                    modifier = Modifier.padding(top = 26.dp), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge)
                if (!offline) Text(stringResource(R.string.home_feed_failed_description),
                    modifier = Modifier.padding(top = 8.dp), color = colors.textMuted,
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                SoundScapeButton(stringResource(R.string.settings_retry), retry,
                    Modifier.padding(top = 6.dp).width(169.dp), compact = true)
            }
        }
    }
}
