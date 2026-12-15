package com.soundscape.app.core.domain.model

import java.util.UUID

/** An ordered catalog credit. A display name alone never identifies an artist. */
data class ArtistCredit(val id: UUID?, val name: String)

/** Matches the catalog's display format without parsing punctuation inside names. */
fun List<ArtistCredit>.artistLabel(): String? = joinToString(", ") { it.name }.ifBlank { null }
