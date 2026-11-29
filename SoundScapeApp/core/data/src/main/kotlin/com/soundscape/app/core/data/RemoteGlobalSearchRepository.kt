package com.soundscape.app.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.GlobalSearch
import com.soundscape.app.core.domain.repository.GlobalSearchRepository
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchFacet
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.core.domain.repository.SearchPlaceKind
import com.soundscape.app.core.domain.repository.SearchOption
import com.soundscape.app.core.network.GlobalSearchApi
import com.soundscape.app.core.network.GlobalSearchRequestDto
import com.soundscape.app.core.network.GlobalSearchPageDto
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.searchStore by preferencesDataStore(name = "global_search")
private val historyKey = stringPreferencesKey("history")
private const val HISTORY_LIMIT = 20
private const val MAX_QUERY_LENGTH = 200
private const val MAX_PAGE_SIZE = 50
private const val MAX_OFFSET = 1000

class RemoteGlobalSearchRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val api: Lazy<GlobalSearchApi>,
    private val remote: RemoteCall,
) : GlobalSearchRepository {
    private val store = context.searchStore
    override val history = store.data.map { decodeHistory(it[historyKey]) }.catch {
        if (it is IOException) emitAll(flowOf(emptyList())) else throw it
    }

    override suspend fun rememberQuery(query: String) {
        store.edit { preferences ->
            val recent = decodeHistory(preferences[historyKey]).filterNot { it.equals(query, ignoreCase = true) }
            preferences[historyKey] = Json.encodeToString((listOf(query) + recent).take(HISTORY_LIMIT))
        }
    }

    override suspend fun clearHistory() {
        store.edit { it.remove(historyKey) }
    }

    override suspend fun search(request: GlobalSearch, limit: Int, offset: Int): DomainResult<Page<SearchHit>> {
        if (request.query.length !in 1..MAX_QUERY_LENGTH || limit !in 1..MAX_PAGE_SIZE || offset !in 0..MAX_OFFSET) {
            return DomainResult.Failure(DomainError.Validation("search", "outside_range"))
        }
        val dto = request.toDto(limit, offset)
        return remote.execute({ api.get().search(dto) }) { response ->
            response.toDomain(limit, offset, request.includePublicMusicPins)
        }
    }

    override suspend fun options(facet: SearchFacet): DomainResult<List<SearchOption>> =
        remote.execute({ if (facet == SearchFacet.Genre) api.get().genres() else api.get().moods() }) { rows ->
            rows.map { SearchOption(it.id, it.name) }
        }

    private fun GlobalSearch.toDto(limit: Int, offset: Int) = GlobalSearchRequestDto(
        query, categories = category?.let { listOf(it.name) },
        genreIds = filters.selectedGenreIds, moodIds = filters.selectedMoodIds,
        onlyInApp = filters.onlyInApp, limit = limit, offset = offset, includePublicMusicPins = includePublicMusicPins,
    )

    private fun decodeHistory(raw: String?): List<String> =
        raw?.let { runCatching { Json.decodeFromString<List<String>>(it) }.getOrDefault(emptyList()) }.orEmpty()
}

internal fun GlobalSearchPageDto.toDomain(
    requestLimit: Int, requestOffset: Int, includePublicMusicPins: Boolean,
): Page<SearchHit> {
    require(limit == requestLimit && offset == requestOffset && items.size <= limit)
    val mapped = items.map {
        val category = SearchCategory.valueOf(it.category)
        val wireKind = it.placeKind?.let(SearchPlaceKind::valueOf)
        require(wireKind == null || category == SearchCategory.PLACE)
        require(includePublicMusicPins || wireKind != SearchPlaceKind.PIN)
        val kind = if (category == SearchCategory.PLACE && !includePublicMusicPins) SearchPlaceKind.PLACE else wireKind
        require(category != SearchCategory.PLACE || kind != null)
        require(it.title.isNotBlank())
        SearchHit(category, it.id.toUuid(), it.title, it.subtitle, it.coverPath,
            it.availability?.let(TrackAvailability::valueOf), kind)
    }
    return Page(mapped, hasMore && offset + limit <= MAX_OFFSET)
}
