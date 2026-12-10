package com.soundscape.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.R as Art

@Composable
internal fun ArtistPage(name: String?, back: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize().background(colors.background).verticalScroll(rememberScrollState())
        .testTag("artist-page"), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtistHeader(name, back)
        if (name != null) ArtistMusicSections()
    }
}

@Composable
private fun ArtistHeader(name: String?, back: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth().background(colors.playerTrack).heightIn(min = 318.dp)
        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.size(44.dp).background(colors.textMuted, CircleShape)
            .clickable(role = Role.Button, onClick = back), contentAlignment = Alignment.Center) {
            Icon(painterResource(Art.drawable.ic_ss03_chevron_left), stringResource(R.string.artist_page_back),
                Modifier.size(20.dp), tint = colors.surface)
        }
        Text(name ?: stringResource(R.string.artist_page_unavailable), color = colors.text,
            style = SoundScapeTypography.displayLarge)
    }
}

@Composable
private fun ArtistMusicSections() {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth().offset(y = (-18).dp)
        .background(colors.background, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ArtistTrackHeading()
            ArtistEmptyCard(Art.drawable.ic_music, R.string.artist_page_tracks_empty)
            Text(stringResource(R.string.artist_page_albums), color = colors.text,
                modifier = Modifier.padding(top = 18.dp), style = SoundScapeTypography.titleLarge)
            ArtistEmptyCard(Art.drawable.ic_ss05_disc_3, R.string.artist_page_albums_empty)
        }
    }
}

@Composable
private fun ArtistTrackHeading() {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.artist_page_tracks), Modifier.weight(1f), color = colors.text,
            style = SoundScapeTypography.titleLarge)
        ArtistDisabledAction(Art.drawable.ic_ss03_shuffle, R.string.artist_page_shuffle)
        ArtistDisabledAction(Art.drawable.ic_ss03_play_filled, R.string.artist_page_play, filled = true)
    }
}

@Composable
private fun ArtistDisabledAction(icon: Int, label: Int, filled: Boolean = false) {
    val colors = SoundScapeTheme.colors
    Box(Modifier.size(48.dp).then(if (filled) Modifier.background(colors.playerTrack, CircleShape) else Modifier)
        .clickable(enabled = false, role = Role.Button) {}, contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(24.dp), tint = colors.textMuted)
    }
}

@Composable
private fun ArtistEmptyCard(icon: Int, message: Int) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth().heightIn(min = 120.dp).background(colors.surface, RoundedCornerShape(16.dp))
        .padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Icon(painterResource(icon), null, Modifier.size(28.dp), tint = colors.primary)
        Text(stringResource(message), color = colors.text, textAlign = TextAlign.Center,
            style = SoundScapeTypography.labelLarge)
    }
}
