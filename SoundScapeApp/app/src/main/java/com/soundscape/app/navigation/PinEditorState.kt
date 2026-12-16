package com.soundscape.app.navigation

import androidx.lifecycle.SavedStateHandle
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.repository.ProfileSession

internal fun SavedStateHandle.claimPinEditor(owner: EditorSession): Boolean {
    val bound = get<String>("owner")
    if (bound != null) return bound == owner.account.toString()
    set("owner", owner.account.toString())
    return true
}

internal fun ProfileSession.ownsPinEditor(owner: EditorSession) =
    accountId.value == owner.account && signInIdentity.value == owner.identity

internal fun SavedStateHandle.initialPinInput(): LocalContentInput.Pin {
    val latitude = get<String>("lat")?.toDoubleOrNull()
    val longitude = get<String>("lon")?.toDoubleOrNull()
    val point = if (latitude != null && longitude != null) validatedPickerPoint(latitude, longitude) else null
    return LocalContentInput.Pin(coordinates = point)
}
