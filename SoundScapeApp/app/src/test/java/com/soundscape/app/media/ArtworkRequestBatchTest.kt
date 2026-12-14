package com.soundscape.app.media

import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkRequestBatchTest {
    @Test fun coalescesDuplicateRequestsAndPreservesOrder() = runBlocking {
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val queue = Channel<UUID>(Channel.UNLIMITED)
        listOf(first, first, second, first).forEach { queue.send(it) }

        assertEquals(listOf(first, second), queue.receiveArtworkBatch(delayMs = 0).toList())
        assertTrue(queue.tryReceive().isFailure)
    }

    @Test fun boundsEachQueryAndLeavesTheRemainingIdsForNextQuery() = runBlocking {
        val ids = List(52) { UUID.randomUUID() }
        val queue = Channel<UUID>(Channel.UNLIMITED)
        ids.forEach { queue.send(it) }

        assertEquals(ids.take(50), queue.receiveArtworkBatch(delayMs = 0).toList())
        assertEquals(ids.drop(50), queue.receiveArtworkBatch(delayMs = 0).toList())
    }
}
