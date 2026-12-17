package com.soundscape.app.core.data

import com.soundscape.app.core.data.LocalNetworkDataTest.Companion.localKey
import com.soundscape.app.core.data.LocalNetworkDataTest.Companion.success
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.network.EditorialApi
import com.soundscape.app.core.network.MediaApi
import com.soundscape.app.core.network.MediaWriteApi
import com.soundscape.app.core.network.PhotoGalleryApi
import java.util.Base64
import java.util.UUID
import org.junit.Assume.assumeTrue

internal class CloseFixture {
    private val key = closeKey()
    val guest = LocalNetworkDataTest.Client(key)

    suspend fun client(role: String): LocalNetworkDataTest.Client = LocalNetworkDataTest.Client(key).apply {
        account.signIn("network-data-close-$role@example.com", "Local-Close-Fixture-Only-56").success()
    }
}

private fun closeKey(): String {
    assumeTrue(System.getenv("SS_NETWORK_DATA_CLOSE") == "1")
    return localKey()
}

internal val closeCity = UUID.fromString("cc010000-0000-4000-8000-000000000002")
internal const val CLOSE_GENRE = 30100
internal val closeTracks = (1..12).map {
    UUID.fromString("cc010000-0000-4000-8001-${it.toString().padStart(12, '0')}")
}

internal val closeImage = MediaReference("content://network-data-close/image")
internal val replacementImage = MediaReference("content://network-data-close/replacement")
internal val png = Base64.getDecoder().decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jwWQAAAAASUVORK5CYII=",
)
internal val gif = "GIF89a".encodeToByteArray()
internal val replacementPng = png + byteArrayOf(0)

internal fun LocalNetworkDataTest.Client.writer() = RemoteMediaWriter(
    api(MediaWriteApi::class.java), remote, authorization, state,
) { reference ->
    when (reference.value) {
        closeImage.value -> png.inputStream()
        replacementImage.value -> replacementPng.inputStream()
        "content://network-data-close/invalid" -> gif.inputStream()
        "content://network-data-close/oversize" -> ByteArray(10 * 1024 * 1024 + 1).inputStream()
        else -> null
    }
}

internal fun LocalNetworkDataTest.Client.images() = RemoteMediaReader(api(MediaApi::class.java), remote, session)

internal fun LocalNetworkDataTest.Client.gallery() =
    RemotePhotoGalleryReader(api(PhotoGalleryApi::class.java), shares, session, remote)

internal fun LocalNetworkDataTest.Client.profile() =
    RemoteProfileEditor(profiles, remote, state, authorization, writer())

internal fun LocalNetworkDataTest.Client.editorial() =
    RemoteEditorial(api(EditorialApi::class.java), session, remote, writer())

internal suspend fun LocalNetworkDataTest.Client.accountId(): UUID =
    requireNotNull(account.currentUser().success()).id

internal fun DomainResult<*>.failure() = (this as DomainResult.Failure).error
