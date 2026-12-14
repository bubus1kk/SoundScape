package com.soundscape.app.media

import java.util.UUID
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay

private const val PAGE_SIZE = 50
private const val BATCH_DELAY_MS = 60L

/** Wait briefly for visible rows, then make one bounded request per batch of distinct tracks. */
internal suspend fun ReceiveChannel<UUID>.receiveArtworkBatch(
    limit: Int = PAGE_SIZE,
    delayMs: Long = BATCH_DELAY_MS,
): Set<UUID> {
    require(limit > 0)
    val ids = linkedSetOf(receive())
    delay(delayMs)
    while (ids.size < limit) {
        ids.add(tryReceive().getOrNull() ?: break)
    }
    return ids
}
