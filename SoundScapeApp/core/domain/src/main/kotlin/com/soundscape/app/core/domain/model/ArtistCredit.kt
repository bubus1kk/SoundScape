package com.soundscape.app.core.domain.model

import java.util.UUID

data class ArtistCredit(val id: UUID?, val name: String)

fun List<ArtistCredit>.artistLabel(): String? = joinToString(", ") { it.name }.ifBlank { null }
