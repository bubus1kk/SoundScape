package com.soundscape.app.presentation.diary

import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiaryChronologyTest {
    private val paris = record("Париж", LocalDate.of(2026, 10, 14))
    private val berlin = record("Берлин", LocalDate.of(2026, 9, 22))
    private val undated = record("Черновик", null, DiaryRecordStatus.Draft)

    @Test
    fun groupsEventDatesNewestFirstAndKeepsOneRecordPerId() {
        val records = listOf(undated, berlin, paris, paris.copy(title = "Duplicate"))
        val groups = diaryChronology(records, diaryFilter("", null))
        assertEquals(listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 9), null), groups.keys.toList())
        assertEquals(listOf(paris, berlin, undated), groups.values.flatten())
        assertNull(undated.point)
        assertEquals(0, berlin.photoCount)
    }

    @Test
    fun combinesCaseInsensitivePlaceSearchWithInclusiveMonthAndResetsFilters() {
        val records = listOf(berlin, paris, undated)
        assertEquals(listOf(paris), diaryChronology(records, diaryFilter("  ПАРИЖ ", YearMonth.of(2026, 10)))
            .values.flatten())
        assertTrue(diaryChronology(records, diaryFilter("Париж", YearMonth.of(2026, 9))).isEmpty())
        assertEquals(3, diaryChronology(records, diaryFilter("", null)).values.flatten().size)
    }

    @Test
    fun datesMatchExactlyAndRespectTheMonthFilter() {
        val records = listOf(undated, berlin, paris)
        fun search(text: String, month: YearMonth? = null) =
            diaryChronology(records, diaryFilter(text, month)).values.flatten()
        listOf(" 14.10.2026 ", "2026-10-14", "14 ОКТЯБРЯ 2026", "октябрь 2026").forEach {
            assertEquals(listOf(paris), search(it))
        }
        assertTrue(search("4 октября 2026").isEmpty())
        assertTrue(search("14.10.2026", YearMonth.of(2026, 9)).isEmpty())
    }

    @Test
    fun opensServerRecordsAndResumesUnconfirmedLocalRecordsById() {
        assertEquals(DiaryDestination.Open(paris.id), paris.destination)
        assertEquals(DiaryDestination.ResumeDraft(undated.id), undated.destination)
    }

    private fun record(place: String, date: LocalDate?, status: DiaryRecordStatus = DiaryRecordStatus.Saved) =
        DiaryRecord(UUID.randomUUID(), "Музыка", date, place, null, null, emptyList(), 0, Visibility.PRIVATE, status)
}
