package com.soundscape.app.presentation.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import com.soundscape.app.core.domain.model.ArtistCredit
import com.soundscape.app.core.domain.model.artistLabel
import java.util.UUID

/** An empty credit list requests a lookup by track ID. */
typealias OpenTrackArtists = (UUID, List<ArtistCredit>) -> Unit

val LocalOpenTrackArtists = staticCompositionLocalOf<OpenTrackArtists?> { null }

@Composable
fun artistLinks(
    track: UUID?, text: String, credits: List<ArtistCredit> = emptyList(), artists: String? = text,
): AnnotatedString {
    val open = LocalOpenTrackArtists.current
    return remember(track, text, credits, artists, open) {
        val label = artists?.takeIf { it.isNotBlank() && text.startsWith(it) }
        if (track == null || open == null || label == null) {
            AnnotatedString(text)
        } else {
            linkedCredits(track, text, label, credits, open)
        }
    }
}

internal fun linkedCredits(
    track: UUID, text: String, artists: String, credits: List<ArtistCredit>, open: OpenTrackArtists,
): AnnotatedString = buildAnnotatedString {
    append(text)
    fun link(start: Int, end: Int, selection: List<ArtistCredit>) {
        val tag = selection.singleOrNull()?.id ?: track
        addLink(LinkAnnotation.Clickable(tag.toString(), TextLinkStyles(style = SpanStyle())) {
            open(track, selection)
        }, start, end)
    }
    // Only the catalog knows where an artist name ends. Suffixes (duration, source) stay plain.
    if (credits.artistLabel() == artists) {
        var offset = 0
        for (credit in credits) {
            val end = offset + credit.name.length
            if (credit.id != null && end > offset) link(offset, end, listOf(credit))
            offset = end + ", ".length
        }
    } else {
        link(0, artists.length, credits)
    }
}
