package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.Discovery
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.flatMap
import com.soundscape.app.core.domain.repository.MusicPlaceRepository
import com.soundscape.app.core.domain.repository.RandomSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val MAX_PLACE_ATTEMPTS = 8

/** Selects a random public place and one eligible track from that place. */

class DiscoverRandomPlaceTrackUseCase(private val places: MusicPlaceRepository, private val random: RandomSource) {
    private val poolLock = Mutex()
    private var prepared: PreparedPool? = null

    suspend fun prepare() {
        poolLock.withLock {
            if (prepared?.fresh() != true) readPool {}
        }
    }

    /** Returns a discovery, an empty selection, or the first failure from the discovery ports. */
    suspend operator fun invoke(trace: (String) -> Unit = {}): DomainResult<Discovery?> {
        val warm = poolLock.withLock { prepared?.takeIf { it.fresh() } }
        if (warm != null) {
            trace("CandidatePoolReady source=prepared size=${warm.items.size}")
            val result = choose(warm.items).flatMap { candidate ->
                if (candidate == null) DomainResult.Success(null)
                else places.revalidateDiscoveryCandidate(candidate).flatMap { fresh ->
                    if (fresh == null) DomainResult.Success(null) else discover(fresh, trace)
                }
            }
            if (result !is DomainResult.Success || result.value != null) return result
            trace("prepared candidate no longer eligible")
            poolLock.withLock { if (prepared === warm) prepared = null }
        }
        return poolLock.withLock { readPool(trace) }.flatMap { findPlayable(it.toMutableList(), trace) }
    }

    private suspend fun readPool(trace: (String) -> Unit): DomainResult<List<MapPlace>> {
        val start = TimeSource.Monotonic.markNow()
        val result = places.getDiscoveryCandidates(PageRequest(limit = MAX_PLACE_PAGE_SIZE))
        trace("CandidatePoolReady source=cold durationMs=${start.elapsedNow().inWholeMilliseconds}")
        return result.flatMap { page ->
            val items = page.items.distinctBy { it.kind to it.id }
            // Only the additive public endpoint supplies this marker.
            if (items.any(MapPlace::isEditorialCity)) prepared = PreparedPool(items, TimeSource.Monotonic.markNow())
            DomainResult.Success(items)
        }
    }

    private suspend fun findPlayable(
        candidates: MutableList<MapPlace>,
        trace: (String) -> Unit,
        attempts: Int = MAX_PLACE_ATTEMPTS,
    ): DomainResult<Discovery?> =
        if (candidates.isEmpty() || attempts == 0) {
            trace("NoCandidates reason=${if (candidates.isEmpty()) "pool_exhausted" else "attempt_limit"}")
            DomainResult.Success(null)
        }
        else choose(candidates).flatMap { place ->
            checkNotNull(place)
            candidates.remove(place)
            discover(place, trace).flatMap { result ->
                if (result != null) DomainResult.Success(result) else findPlayable(candidates, trace, attempts - 1)
            }
        }

    private suspend fun discover(place: MapPlace, trace: (String) -> Unit): DomainResult<Discovery?> {
        trace("CandidateSelected kind=${place.kind} editorial=${place.isEditorialCity}")
        if (place.kind == MapPlaceKind.CITY && place.isEditorialCity) {
            return DomainResult.Success(Discovery(place, null))
        }
        val start = TimeSource.Monotonic.markNow()
        trace("MusicLoadingStarted phase=eligibility")
        val result = loadMusic(place)
        val duration = start.elapsedNow().inWholeMilliseconds
        trace("MusicLoadingFinished phase=eligibility durationMs=$duration")
        return result.flatMap { track -> DomainResult.Success(track?.let { Discovery(place, it) }) }
    }

    suspend fun loadMusic(place: MapPlace): DomainResult<Track?> =
        places.getCandidateTracks(place)
            .flatMap { tracks -> choose(tracks.filter { it.validate() is DomainResult.Success }) }

    private suspend fun <T : Any> choose(items: List<T>): DomainResult<T?> {
        if (items.isEmpty()) return DomainResult.Success(null)
        return random.nextIndex(items.size).flatMap { index ->
            val item = items.getOrNull(index)
            if (item == null) DomainResult.Failure(DomainError.Unexpected) else DomainResult.Success(item)
        }
    }

    private data class PreparedPool(val items: List<MapPlace>, val created: TimeSource.Monotonic.ValueTimeMark) {
        fun fresh() = created.elapsedNow() < 60.seconds
    }
}
