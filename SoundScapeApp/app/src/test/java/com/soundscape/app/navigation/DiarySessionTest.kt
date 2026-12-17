package com.soundscape.app.navigation

import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryDraftInput
import com.soundscape.app.core.domain.model.DiaryDraftPhoto
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.Page
import java.time.LocalDate
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiarySessionTest {
    private val firstAccount = UUID.randomUUID()
    private val secondAccount = UUID.randomUUID()
    private val first = record(firstAccount)
    private val second = record(secondAccount)

    @Test
    fun snapshotExcludesOtherAccountsEditsAndPhotoDraftsEvenWithMatchingIds() {
        val own = DiaryDraft(UUID.randomUUID(), DiaryDraftScope.Account(firstAccount),
            DiaryDraftInput(title = "Own"), Instant.EPOCH, Instant.EPOCH, 1)
        val foreign = own.copy(scope = DiaryDraftScope.Account(secondAccount), input = DiaryDraftInput(
            title = "Other", photos = listOf(DiaryDraftPhoto(UUID.randomUUID()))))
        val snapshot = DiarySnapshot(DiaryOwner(firstAccount, UUID.randomUUID()), DiaryLoad(listOf(first, second)),
            DomainResult.Success(listOf(foreign, own)), listOf(second.copy(id = first.id)), false)
        assertEquals(listOf(own), snapshot.localDrafts())
        val rows = snapshot.screenState().records
        assertEquals(listOf(own.id, first.id), rows.map { it.id })
        assertTrue(rows.last().saved)
        val denied = snapshot.copy(load = snapshot.load.copy(error = DomainError.Forbidden))
        assertTrue(denied.screenState().records.isEmpty())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun ignoresFirstAccountsLatePageAndFiltersRowsByCurrentOwner() = runTest {
        var account = firstAccount
        val delayed = CompletableDeferred<DomainResult<Page<DiaryEntry>>>()
        val former = async {
            readDiaryPages(firstAccount, DiaryLoad(), { account == firstAccount }) { delayed.await() }
        }
        runCurrent()

        account = secondAccount
        val current = readDiaryPages(secondAccount, DiaryLoad(), { account == secondAccount }) {
            DomainResult.Success(Page(listOf(first, second), false))
        }
        delayed.complete(DomainResult.Success(Page(listOf(first), false)))

        assertTrue(former.await().entries.isEmpty())
        assertEquals(listOf(second), current.entries)
    }

    @Test
    fun readsOffsetPagesDeduplicatesAndRetainsRowsOnlyOnTemporaryFailure() = runTest {
        val another = record(firstAccount)
        val offsets = mutableListOf<Int>()
        val page = readDiaryPages(firstAccount, DiaryLoad(), { true }) {
            offsets += it.page.offset
            val rows = if (it.page.offset == 0) Page(listOf(first), true)
            else Page(listOf(first, another), false)
            DomainResult.Success(rows)
        }
        assertEquals(listOf(0, 1), offsets)
        assertEquals(listOf(first, another), page.entries)

        val failed = readDiaryPages(firstAccount, page, { true }) { DomainResult.Failure(DomainError.Network) }
        assertEquals(page.entries, failed.entries)
        assertEquals(DomainError.Network, failed.error)

        val revoked = readDiaryPages(firstAccount, failed, { true }) {
            DomainResult.Failure(DomainError.Unauthenticated)
        }
        assertTrue(revoked.entries.isEmpty())
    }

    private fun record(owner: UUID) = DiaryEntry(
        UUID.randomUUID(), owner, "Synthetic diary", LocalDate.of(2026, 10, 14), listOf(UUID.randomUUID()),
        emptyList(), 1, locationName = "Fixture city",
    )
}
