package com.soundscape.app.core.domain.model

import java.util.UUID

/** Stable identity and concurrency precondition for one mutation. */
data class MutationIdentity(
    val accountId: UUID,
    val objectId: UUID,
    val idempotencyKey: UUID,
    val expectedRevision: Long? = null,
) {
    init { require(expectedRevision == null || expectedRevision > 0) }
}
