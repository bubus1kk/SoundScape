package com.soundscape.app.navigation

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout

private const val TABLET_MINIMUM_WIDTH_DP = 600

/** Chooses the SS01 layout using available screen class and orientation. */
@Composable
internal fun currentHomeLayout(): HomeLayout {
    val configuration = LocalConfiguration.current
    return when {
        configuration.smallestScreenWidthDp >= TABLET_MINIMUM_WIDTH_DP -> HomeLayout.Tablet
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE -> HomeLayout.Landscape
        else -> HomeLayout.Portrait
    }
}

/** Tab rail shared by the approved wide Music and Library variants. */
@Composable
internal fun HomeNavigationRail(
    layout: HomeLayout,
    selectedTab: AppDestination = AppDestination.Music,
    navigate: (AppDestination) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val tablet = layout == HomeLayout.Tablet
    Surface(Modifier.fillMaxHeight().width(if (tablet) 80.dp else 68.dp), color = colors.surface) {
        Column(
            Modifier.padding(start = if (tablet) 8.dp else 5.dp, top = if (tablet) 36.dp else 24.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(if (tablet) 28.dp else 14.dp)) {
            AppDestination.entries.forEach { destination ->
                val selected = destination == selectedTab
                val tint = if (selected) colors.primary else colors.textMuted
                Surface(color = if (selected) colors.primarySoft else colors.surface,
                    shape = RoundedCornerShape(14.dp)) {
                    Column(
                        Modifier.width(if (tablet) 64.dp else 58.dp).heightIn(min = if (tablet) 76.dp else 62.dp)
                            .selectable(selected, role = Role.Tab) { navigate(destination) }
                            .padding(top = if (tablet) 9.dp else 5.dp, bottom = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(painterResource(destination.icon), null, Modifier.size(if (tablet) 24.dp else 22.dp),
                            tint = tint)
                        Text(stringResource(if (destination == AppDestination.Library) R.string.home_nav_library_short
                        else destination.label), textAlign = TextAlign.Center, color = tint,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = if (tablet) 11.sp else 9.sp, lineHeight = 14.sp,
                            ))
                    }
                }
            }
        }
    }
}

@Composable
internal fun homeScaffoldColor(onHome: Boolean, layout: HomeLayout) =
    if (onHome && layout != HomeLayout.Portrait) SoundScapeTheme.colors.surface
    else SoundScapeTheme.colors.background
