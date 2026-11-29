package com.soundscape.app.core.data

import com.soundscape.app.core.data.LocalNetworkDataTest.Client
import com.soundscape.app.core.data.LocalNetworkDataTest.Companion.success
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.EditorialContent
import com.soundscape.app.core.domain.model.EditorialRevision
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.PageRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real revision and permission transitions using the disposable editorial catalog. */
class LocalEditorialCloseTest {
    @Test fun editorPreparesAndEntitledAdminPublishes() = runBlocking {
        val fixture = CloseFixture()
        val editor = fixture.client("editor").editorial()
        val publisher = fixture.client("publisher")
        val publication = publisher.editorial()
        val guest = fixture.guest
        val city = editor.cities(PageRequest()).success().items.single { it.id == closeCity }
        assertEquals("Berlin", city.title)
        val asset = editor.uploadCover(closeCity, closeImage).success()
        val content = EditorialContent(
            "Close QA editorial", "Synthetic editorial description", asset, listOf(CLOSE_GENRE),
            listOf(CLOSE_GENRE), closeTracks,
        )
        val draft = editor.save(EditorialRevision(closeCity, 0), content).success()
        assertEquals(draft, editor.draft(closeCity).success())
        assertNull(guest.places.getPlace(closeCity).success().playlistId)
        assertEquals(DomainError.Unauthenticated, guest.editorial().draft(closeCity).failure())
        assertDenied(fixture.client("owner"), fixture.client("admin"), editor, draft.version)
        val ready = editor.check(draft.version).success()
        assertEquals(10, ready.inAppCount)
        assertEquals(2, ready.externalOnlyCount)
        assertTrue(ready.readyForApproval)
        assertFalse(ready.readyForPublication)
        assertEquals(publisher.accountId(), publication.approve(draft.version).success().approval?.approvedBy)

        val revised = editor.save(draft.version, content.copy(description = "Revised synthetic text")).success()
        assertEquals(draft.version.revision + 1, revised.version.revision)
        assertNull(revised.approval)
        assertTrue(publication.publish(draft.version).failure() is DomainError.RevisionMismatch)
        assertFalse(editor.check(revised.version).success().approvalValid)
        publication.approve(revised.version).success()
        val published = publication.publish(revised.version).success()
        val playlistId = requireNotNull(published.playlistId)
        assertEquals(revised.version.revision, published.publishedRevision)
        assertEquals(playlistId, guest.places.getPlace(closeCity).success().playlistId)
        assertEquals(closeTracks, guest.playlists.get(playlistId).success().items.map { it.track.id })
        assertImage(guest, MediaImageRequest(MediaObjectType.PLAYLIST, playlistId), png)
        val hidden = publication.unpublish(published.version).success()
        assertNull(hidden.publishedRevision)
        assertEquals(DomainError.NotFound, guest.playlists.get(playlistId).failure())
        assertNull(guest.places.getPlace(closeCity).success().playlistId)
    }

    private suspend fun assertDenied(
        owner: Client, admin: Client, editor: RemoteEditorial, revision: EditorialRevision,
    ) {
        assertEquals(DomainError.Forbidden, owner.editorial().cities(PageRequest()).failure())
        assertEquals(DomainError.Forbidden, owner.editorial().uploadCover(closeCity, closeImage).failure())
        for (subject in listOf(editor, admin.editorial())) {
            assertEquals(DomainError.Forbidden, subject.approve(revision).failure())
            assertEquals(DomainError.Forbidden, subject.publish(revision).failure())
        }
    }
}
