package com.soundscape.app.presentation.diary

import com.soundscape.app.core.domain.model.DiaryQuery
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

/** Identifies upcoming diary destinations without carrying private content in the navigation stack. */
sealed interface DiaryDestination {
    data class Open(val entryId: UUID) : DiaryDestination
    data object Create : DiaryDestination
    data class Edit(val entryId: UUID) : DiaryDestination
    data class ResumeDraft(val draftId: UUID) : DiaryDestination
}

enum class DiaryRecordStatus { Saved, Draft, Pending, Conflict, Rejected }

data class DiaryRecord(
    val id: UUID,
    val title: String,
    val date: LocalDate?,
    val location: String?,
    val body: String?,
    val point: GeoPoint?,
    val tracks: List<UUID>,
    val photoCount: Int,
    val visibility: Visibility,
    val status: DiaryRecordStatus,
    val saved: Boolean = status == DiaryRecordStatus.Saved,
) {
    val destination: DiaryDestination
        get() = if (saved) DiaryDestination.Open(id) else DiaryDestination.ResumeDraft(id)
}

fun diaryFilter(text: String, month: YearMonth?) = DiaryQuery(
    from = month?.atDay(1),
    until = month?.atEndOfMonth(),
    locationQuery = text.trim().takeIf(String::isNotEmpty),
)

fun diaryChronology(records: List<DiaryRecord>, query: DiaryQuery): Map<YearMonth?, List<DiaryRecord>> =
    records.distinctBy(DiaryRecord::id)
        .filter { record ->
            val date = record.date
            (query.from == null || date != null && date >= query.from) &&
                (query.until == null || date != null && date <= query.until) &&
                (query.locationQuery.isNullOrBlank() ||
                    record.location.orEmpty().contains(query.locationQuery.orEmpty(), ignoreCase = true) ||
                    record.title.contains(query.locationQuery.orEmpty(), ignoreCase = true))
        }
        .sortedWith(compareByDescending<DiaryRecord> { it.date }.thenBy { it.id })
        .groupBy { it.date?.let(YearMonth::from) }

data class DiaryScreenState(
    val records: List<DiaryRecord> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val offline: Boolean = false,
    val guest: Boolean = false,
) {
    internal val unavailable: Boolean get() = loading || failed || offline
}

class DiaryActions(
    val back: () -> Unit,
    val signIn: () -> Unit,
    val retry: () -> Unit,
    val navigate: (DiaryDestination) -> Unit,
)
