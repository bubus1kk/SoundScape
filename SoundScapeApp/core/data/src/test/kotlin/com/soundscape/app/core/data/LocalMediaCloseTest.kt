package com.soundscape.app.core.data

import com.soundscape.app.core.data.LocalNetworkDataTest.Client
import com.soundscape.app.core.data.LocalNetworkDataTest.Companion.success
import com.soundscape.app.core.domain.model.AvatarChange
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.PhotoGalleryType
import com.soundscape.app.core.network.MediaWriteApi
import com.soundscape.app.core.network.SessionCredential
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Tag

/** Real Storage, PostgREST and v1-media against the opt-in CLOSE fixture. */
class LocalMediaCloseTest {
    @Test fun avatarAndPlaylistReplacement() = runBlocking {
        val fixture = CloseFixture()
        val owner = fixture.client("owner")
        val other = fixture.client("other")
        val id = owner.accountId()
        val original = owner.profile().uploadAvatar(closeImage).success()
        val avatar = MediaImageRequest(MediaObjectType.PROFILE, id)
        val name = requireNotNull(owner.account.currentUser().success()).displayName
        owner.profile().update(ProfileEdit(name, AvatarChange.Replace(original))).success()
        assertImage(owner, avatar, png)
        assertImage(fixture.guest, avatar, png)

        val writer = owner.writer()
        val firstCover = writer.upload(closeImage).success()
        val playlistId = UUID.randomUUID()
        val input = PlaylistInput(
            "Close media playlist", Visibility.PRIVATE, closeTracks.take(1), coverPath = firstCover,
        )
        val playlist = owner.playlists.save(MutationIdentity(id, playlistId, UUID.randomUUID()), input).success()
        val cover = MediaImageRequest(MediaObjectType.PLAYLIST, playlistId)
        assertImage(owner, cover, png)
        assertEquals(DomainError.NotFound, other.images().read(cover).failure())

        val newer = writer.upload(replacementImage).success()
        val stale = MutationIdentity(id, playlistId, UUID.randomUUID(), playlist.revision + 1)
        assertTrue(owner.playlists.save(stale, input.copy(coverPath = newer)).failure() is DomainError.RevisionMismatch)
        assertImage(owner, cover, png)
        val edit = MutationIdentity(id, playlistId, UUID.randomUUID(), playlist.revision)
        owner.playlists.save(edit, input.copy(coverPath = newer, visibility = Visibility.UNLISTED)).success()
        val link = owner.shares.create(ShareTarget(ShareKind.PLAYLIST, playlistId)).success()
        val proof = MediaShareToken(link.routePath.substringAfter('#'))
        assertEquals(DomainError.NotFound, other.images().read(cover).failure())
        assertImage(other, cover.copy(shareToken = proof), replacementPng)

        assertTrue(writer.cleanup().success() > 0)
        assertImage(owner, avatar, png)
        assertImage(owner, cover, replacementPng)
        owner.profile().update(ProfileEdit(name, AvatarChange.Remove)).success()
        assertEquals(DomainError.NotFound, owner.images().read(avatar).failure())
    }

    @Test fun pinAndDiaryMediaUsePhotoIdentityAndObjectVisibility() = runBlocking {
        val fixture = CloseFixture()
        val owner = fixture.client("owner")
        val other = fixture.client("other")
        val id = owner.accountId()
        val point = GeoPoint.create(52.5, 13.4).success()
        val writer = owner.writer()

        val pinId = UUID.randomUUID()
        val photo = writer.upload(closeImage).success()
        val pinInput = MusicPinInput("Close photo pin", point, closeTracks.take(1), Visibility.PUBLIC,
            photos = listOf(MediaReference(photo)))
        val pin = owner.pins.save(MutationIdentity(id, pinId, UUID.randomUUID()), pinInput).success()
        val pinRead = owner.gallery().read(PhotoGalleryType.PIN, pinId).success().single()
        assertImage(fixture.guest, pinRead, png)
        val replacement = writer.upload(replacementImage).success()
        assertImage(owner, pinRead, png)
        owner.pins.save(MutationIdentity(id, pinId, UUID.randomUUID(), pin.revision),
            pinInput.copy(visibility = Visibility.PRIVATE, photos = listOf(MediaReference(replacement)))).success()
        val replacedPin = owner.gallery().read(PhotoGalleryType.PIN, pinId).success().single()
        assertImage(owner, replacedPin, replacementPng)
        assertEquals(DomainError.NotFound, other.images().read(replacedPin).failure())

        val eventId = UUID.randomUUID()
        val eventPath = writer.upload(closeImage).success()
        val event = DiaryInput("Close photo diary", LocalDate.of(2026, 11, 28), closeTracks.take(1),
            visibility = Visibility.PRIVATE, photos = listOf(MediaReference(eventPath)), coordinates = point)
        owner.diary.save(MutationIdentity(id, eventId, UUID.randomUUID()), event).success()
        val eventRead = owner.gallery().read(PhotoGalleryType.EVENT, eventId).success().single()
        assertImage(owner, eventRead, png)
        assertEquals(DomainError.NotFound, other.images().read(eventRead).failure())
        assertTrue(writer.cleanup().success() > 0)
        assertImage(owner, eventRead, png)
    }

    @Test fun serverRejectsInvalidStorageWritesAndSigning() = runBlocking {
        val fixture = CloseFixture()
        val owner = fixture.client("owner")
        val other = fixture.client("other")
        val id = owner.accountId()
        val otherId = other.accountId()
        val writer = owner.writer()
        assertTrue(writer.upload(MediaReference("content://network-data-close/invalid")).failure()
            is DomainError.Validation)
        assertTrue(writer.upload(MediaReference("content://network-data-close/oversize")).failure()
            is DomainError.Validation)

        val accepted = writer.upload(closeImage).success()
        val filename = accepted.substringAfterLast('/')
        val images = owner.api(MediaWriteApi::class.java).get()
        val probe = owner.api(CloseMediaProbe::class.java).get()
        owner.session.authorized { jwt ->
            val binary = png.toRequestBody("image/png".toMediaType())
            val invalidMime = png.toRequestBody("text/plain".toMediaType())
            val testName = UUID.randomUUID().toString() + ".png"
            assertFalse(images.upload(id.toString(), testName, invalidMime, jwt).isSuccessful)
            val tooLarge = ByteArray(10 * 1024 * 1024 + 1).toRequestBody("image/png".toMediaType())
            assertFalse(images.upload(id.toString(), testName, tooLarge, jwt).isSuccessful)
            assertFalse(images.upload(otherId.toString(), filename, binary, jwt).isSuccessful)
            assertFalse(probe.sign(id.toString(), filename, mapOf("expiresIn" to 60), jwt).isSuccessful)
            assertFalse(probe.signUpload(id.toString(), UUID.randomUUID().toString() + ".png", jwt).isSuccessful)
            com.soundscape.app.core.domain.model.DomainResult.Success(Unit)
        }.success()
        writer.deleteUnattached(accepted).success()
    }
}

internal suspend fun assertImage(client: Client, request: MediaImageRequest, expected: ByteArray) {
    val result = client.images().read(request).success()
    assertEquals("image/png", result.mimeType)
    assertArrayEquals(expected, result.bytes)
}

private interface CloseMediaProbe {
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("storage/v1/object/sign/soundscape-media/users/{id}/{file}")
    suspend fun sign(
        @Path("id") id: String, @Path("file") file: String, @Body body: Map<String, Int>, @Tag jwt: SessionCredential,
    ): Response<JsonObject>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("storage/v1/object/upload/sign/soundscape-media/users/{id}/{file}")
    suspend fun signUpload(
        @Path("id") id: String, @Path("file") file: String, @Tag jwt: SessionCredential,
    ): Response<JsonObject>
}
