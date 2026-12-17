package com.soundscape.app.presentation.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.UUID
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

private const val LANDSCAPE_RECENT_WEIGHT = 430f
private const val LANDSCAPE_RECOMMENDATIONS_WEIGHT = 312f

@Composable
fun HomeScreen(
    state: HomeUiState,
    retry: () -> Unit,
    onAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
    feed: HomeFeed = HomeFeed(),
    layout: HomeLayout = HomeLayout.Portrait,
    playRecording: (HomeRecording) -> Unit = {},
    playlistCover: @Composable (UUID, Modifier) -> Unit = { _, _ -> },
    cityPhoto: @Composable (UUID, Modifier) -> Unit = { _, _ -> },
) {
    val wide = layout != HomeLayout.Portrait
    val sections = feed.sections(state, layout)
    val showRefreshBanner = HomeSection.Refresh in sections
    Column(modifier.fillMaxSize().background(SoundScapeTheme.colors.background)) {
        if (wide) HomeWideHeader(onAction, layout)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().testTag("home-feed"), state = rememberLazyListState(),
            contentPadding = homeContentPadding(layout),
            verticalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 12.dp),
        ) {
            items(sections, key = { it.name }) { section ->
                when (section) {
                    HomeSection.Header -> HomeHeader(onAction)
                    HomeSection.Failure -> HomeFeedFailure(feed.offline, retry)
                    HomeSection.Refresh -> Box(Modifier.padding(bottom = if (wide) 0.dp else 4.dp)) {
                        HomeRefreshNotice(feed.offline, retry)
                    }
                    HomeSection.LandscapeMusic ->
                        LandscapeMusic(feed, playRecording, playlistCover, retry, showRefreshBanner, onAction)
                    HomeSection.Recent -> HomeRecent(feed.recent, layout, playRecording)
                    HomeSection.Recommendations -> Box(Modifier.padding(top = if (wide) 0.dp else 12.dp)) {
                        HomeRecommendations(feed, layout, playlistCover, retry, showRefreshBanner,
                            openArtist = { id, name -> onAction(HomeAction.OpenArtist(id, name)) }) {
                            onAction(HomeAction.OpenPlaylist(it))
                        }
                    }
                    HomeSection.WideCreation -> HomeWideCreation(onAction, layout)
                    HomeSection.Cities -> HomeWorld(state, retry, onAction, cityPhoto, layout, showRefreshBanner)
                    HomeSection.PortraitCreation -> Box(Modifier.padding(top = 12.dp)) { HomeAiCard(onAction) }
                }
            }
        }
    }
}

@Composable
private fun HomeWorld(
    state: HomeUiState,
    retry: () -> Unit,
    onAction: (HomeAction) -> Unit,
    cityPhoto: @Composable (UUID, Modifier) -> Unit,
    layout: HomeLayout,
    showRefreshBanner: Boolean,
) {
    val wide = layout != HomeLayout.Portrait
    Column(
        Modifier.padding(top = if (wide) 0.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            HomeSectionTitle(R.string.home_world, layout)
            if (layout == HomeLayout.Tablet) HomeSectionCaption(stringResource(R.string.home_world_caption))
        }
        HomeCities(state, retry, onAction, cityPhoto, layout, showRefreshBanner)
    }
}

@Composable
private fun LandscapeMusic(
    feed: HomeFeed,
    playRecording: (HomeRecording) -> Unit,
    playlistCover: @Composable (UUID, Modifier) -> Unit,
    retry: () -> Unit,
    showRefreshBanner: Boolean,
    onAction: (HomeAction) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(LANDSCAPE_RECENT_WEIGHT)) {
            HomeRecent(feed.recent, HomeLayout.Landscape, playRecording)
        }
        Column(Modifier.weight(LANDSCAPE_RECOMMENDATIONS_WEIGHT)) {
            HomeRecommendations(feed, HomeLayout.Landscape, playlistCover, retry, showRefreshBanner,
                openArtist = { id, name -> onAction(HomeAction.OpenArtist(id, name)) })
        }
    }
}

@Composable
private fun HomeHeader(onAction: (HomeAction) -> Unit) {
    val colors = SoundScapeTheme.colors
    val profile = stringResource(R.string.home_profile)
    val search = stringResource(R.string.home_search)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(colors.primarySoft)
                .clickable(role = Role.Button, onClick = { onAction(HomeAction.Profile) }),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_user), profile, Modifier.size(20.dp), tint = colors.primary)
        }
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(colors.surfaceAlt)
                .clickable(role = Role.Button, onClick = { onAction(HomeAction.Search) })
                .heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp), tint = colors.textMuted)
            Text(search, style = MaterialTheme.typography.bodyMedium, color = colors.textMuted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HomeWideHeader(onAction: (HomeAction) -> Unit, layout: HomeLayout) {
    val colors = SoundScapeTheme.colors
    val height = if (layout == HomeLayout.Tablet) 54.dp else 42.dp
    Surface(shape = SoundScapeTopBarShape, color = colors.surface) {
        Row(
            Modifier.fillMaxWidth().padding(end = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HomeHeaderAction(R.drawable.ic_search, R.string.home_search, Modifier.size(44.dp, height)) {
                onAction(HomeAction.Search)
            }
            HomeHeaderAction(R.drawable.ic_user, R.string.home_profile, Modifier.size(44.dp, height)) {
                onAction(HomeAction.Profile)
            }
        }
    }
}

@Composable
private fun HomeHeaderAction(icon: Int, label: Int, modifier: Modifier, action: () -> Unit) {
    Box(modifier.clickable(role = Role.Button, onClick = action), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(20.dp), tint = SoundScapeTheme.colors.text)
    }
}

@Composable
private fun HomeAiCard(onAction: (HomeAction) -> Unit) {
    val colors = SoundScapeTheme.colors
    val title = stringResource(R.string.home_ai)
    Surface(color = colors.surfaceAlt, contentColor = colors.text, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().heightIn(min = 116.dp)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 9.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(color = colors.primarySoft, shape = MaterialTheme.shapes.small) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_sparkles), null, Modifier.size(22.dp), tint = colors.primary)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(R.string.home_ai_description), style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted)
                }
            }
            SoundScapeButton(stringResource(R.string.home_create), { onAction(HomeAction.CreatePlaylist) },
                modifier = Modifier.fillMaxWidth(), compact = true)
        }
    }
}

@Composable
private fun HomeWideCreation(onAction: (HomeAction) -> Unit, layout: HomeLayout) {
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        if (layout == HomeLayout.Landscape) HomeSectionTitle(R.string.home_wide_ai, layout)
        HomeWideAiButton(onAction, layout)
    }
}

@Composable
private fun HomeWideAiButton(onAction: (HomeAction) -> Unit, layout: HomeLayout) {
    val tablet = layout == HomeLayout.Tablet
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        SoundScapeButton(
            stringResource(R.string.home_create_with_ai), { onAction(HomeAction.CreatePlaylist) },
            modifier = Modifier.fillMaxWidth().heightIn(min = if (tablet) 48.dp else 42.dp),
            variant = SoundScapeButtonVariant.Secondary, compact = true, shape = RoundedCornerShape(12.dp),
        )
        Icon(
            painterResource(R.drawable.ic_sparkles), null,
            Modifier.padding(start = if (tablet) 14.dp else 10.dp).size(if (tablet) 20.dp else 16.dp),
            tint = SoundScapeTheme.colors.primary,
        )
    }
}
