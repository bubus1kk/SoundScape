package com.soundscape.app.core.domain.model

import java.util.UUID
/** Profile fields safe for existing current and public profile consumers. */
data class UserProfile(val id: UUID, val displayName: String, val bio: String? = null, val hasAvatar: Boolean = false)


private val generatedProfileName = Regex("u_[0-9a-f]{32}")

/** Provisioning uses the same reserved format even when a collision requires a fresh UUID. */
fun UserProfile.hasGeneratedName(): Boolean = generatedProfileName.matches(displayName)

/** Title for the signed-in owner's screen only; never use it in a public profile. */
fun UserProfile.privateProfileTitle(email: String?): String? =
    if (hasGeneratedName()) email?.trim()?.takeUnless(String::isBlank) else displayName
