package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.flatMap
import com.soundscape.app.core.domain.repository.AuthRepository
import com.soundscape.app.core.domain.repository.MusicPinRepository
import java.util.UUID

class CreateMusicPinUseCase(private val auth: AuthRepository, private val pins: MusicPinRepository) {
    suspend operator fun invoke(id: UUID, input: MusicPinInput): DomainResult<MusicPin> =
        validatePin(input)
            .flatMap { auth.requireCurrentUser() }
            .flatMap { pins.create(id, input) }
}
