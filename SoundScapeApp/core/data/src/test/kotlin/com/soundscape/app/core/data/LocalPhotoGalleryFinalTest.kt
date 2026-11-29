package com.soundscape.app.core.data

import com.soundscape.app.core.data.LocalNetworkDataTest.Client
import com.soundscape.app.core.data.LocalNetworkDataTest.Companion.success
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.PhotoGalleryType
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Exercises the production gallery and media readers through the isolated loopback APIs. */
class LocalPhotoGalleryFinalTest {
    @Test fun pinPhotoIdentityAndAccess() = runBlocking { exercise(PhotoGalleryType.PIN, ShareKind.MUSIC_PIN) }

    @Test fun eventPhotoIdentityAndAccess() = runBlocking { exercise(PhotoGalleryType.EVENT, ShareKind.TRAVEL_EVENT) }

    private suspend fun exercise(type: PhotoGalleryType, kind: ShareKind) {
        val fixture = CloseFixture()
        val owner = fixture.client("owner")
        val gallery = Gallery(type, ShareTarget(kind, UUID.randomUUID()), owner)
        val writer = owner.writer()
        val photos = listOf(closeImage, replacementImage, closeImage).map {
            MediaReference(writer.upload(it).success())
        }

        val original = checkPublicGallery(gallery, fixture.guest, photos.take(2))
        checkLink(gallery, fixture.guest, photos.take(2), original)
        checkReplacement(gallery, fixture.client("other"), photos[2], original)
    }

    private suspend fun checkPublicGallery(
        gallery: Gallery, guest: Client, photos: List<MediaReference>,
    ): List<MediaImageRequest> {
        gallery.save(Visibility.PUBLIC, emptyList())
        assertEquals(emptyList<MediaImageRequest>(), gallery.read(gallery.owner).success())
        assertEquals(emptyList<MediaImageRequest>(), gallery.read(guest).success())
        gallery.save(Visibility.PUBLIC, photos)
        val requests = gallery.read(gallery.owner).success()
        assertEquals(2, requests.size)
        assertNotEquals(requests[0].photoId, requests[1].photoId)
        assertEquals(requests, gallery.read(guest).success())
        assertImage(guest, requests[0], png)
        assertImage(guest, requests[1], replacementPng)
        return requests
    }

    private suspend fun checkLink(
        gallery: Gallery, guest: Client, photos: List<MediaReference>, original: List<MediaImageRequest>,
    ) {
        gallery.save(Visibility.UNLISTED, photos.reversed())
        assertEquals(original.reversed(), gallery.read(gallery.owner).success())
        assertEquals(DomainError.NotFound, gallery.read(guest).failure())
        assertEquals(DomainError.NotFound, guest.images().read(original.first()).failure())
        val link = gallery.owner.shares.create(gallery.target).success()
        val token = MediaShareToken(link.routePath.substringAfter('#'))
        val shared = gallery.read(guest, token).success()
        assertEquals(original.reversed().map { it.copy(shareToken = token) }, shared)
        assertImage(guest, shared[0], replacementPng)
        assertImage(guest, shared[1], png)
        assertEquals(
            DomainError.NotFound,
            guest.gallery().read(gallery.type, UUID.randomUUID(), token).failure(),
        )
        gallery.owner.shares.revoke(link.metadata.id).success()
        assertEquals(DomainError.NotFound, gallery.read(guest, token).failure())
        assertEquals(DomainError.NotFound, guest.images().read(shared.first()).failure())
    }

    private suspend fun checkReplacement(
        gallery: Gallery, other: Client, replacement: MediaReference, original: List<MediaImageRequest>,
    ) {
        gallery.save(Visibility.PRIVATE, listOf(replacement))
        val current = gallery.read(gallery.owner).success().single()
        original.forEach {
            assertNotEquals(it.photoId, current.photoId)
            assertEquals(DomainError.NotFound, gallery.owner.images().read(it).failure())
        }
        assertImage(gallery.owner, current, png)
        assertEquals(DomainError.NotFound, gallery.read(other).failure())
        assertEquals(DomainError.NotFound, other.images().read(current).failure())
        gallery.save(Visibility.PRIVATE, emptyList())
        assertEquals(emptyList<MediaImageRequest>(), gallery.read(gallery.owner).success())
        assertEquals(DomainError.NotFound, gallery.owner.images().read(current).failure())
    }

    private class Gallery(val type: PhotoGalleryType, val target: ShareTarget, val owner: Client) {
        private var revision: Long? = null
        private val point = GeoPoint.create(52.5, 13.4).success()

        suspend fun read(reader: Client, token: MediaShareToken? = null) = reader.gallery().read(type, target.id, token)

        suspend fun save(visibility: Visibility, photos: List<MediaReference>) {
            val mutation = MutationIdentity(owner.accountId(), target.id, UUID.randomUUID(), revision)
            revision = when (type) {
                PhotoGalleryType.PIN -> owner.pins.save(
                    mutation, MusicPinInput("Final photo pin", point, closeTracks.take(1), visibility, photos = photos),
                ).success().revision
                PhotoGalleryType.EVENT -> owner.diary.save(
                    mutation, DiaryInput("Final photo event", LocalDate.of(2026, 11, 28), closeTracks.take(1),
                        visibility = visibility, photos = photos, coordinates = point),
                ).success().revision
            }
        }
    }
}
