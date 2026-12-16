package com.soundscape.app.core.domain.model

import java.util.UUID
data class UserProfile(
    val id: UUID,
    val displayName: String,
    val bio: String? = null,
    val hasAvatar: Boolean = false,
    val avatarVersion: String? = null,
)


private val generatedProfileName = Regex("u_[0-9a-f]{32}")

fun UserProfile.hasGeneratedName(): Boolean = generatedProfileName.matches(displayName)

fun UserProfile.privateProfileTitle(email: String?): String? =
    if (hasGeneratedName()) email?.trim()?.takeUnless(String::isBlank) else displayName
