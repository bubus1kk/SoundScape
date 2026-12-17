package com.soundscape.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.media.CoverPreviews
import com.soundscape.app.media.PublishedCover
import com.soundscape.app.media.CoverStorage
import com.soundscape.app.media.EncodedCover
import java.io.File
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "cover-storage-${UUID.randomUUID()}")
    private val store = CoverStorage({ directory }, budget = 8192, memoryBytes = 512)
    private val image = EncodedCover(ByteArray(3200) { it.toByte() }, "image/png")

    @Test fun smallPreviewsRespectVersionOwnerExpiryAndRevocation() {
        val previews = CoverPreviews(20 * 16 * 16 * 4)
        val request = MediaImageRequest(MediaObjectType.PLAYLIST, UUID.randomUUID())
        val cover = PublishedCover(request, "editorial/covers/${UUID.randomUUID()}.png")
        val changed = cover.copy(path = "editorial/covers/${UUID.randomUUID()}.png")
        previews.remember(cover, Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888), 10)
        val visible = requireNotNull(previews.peek(cover, 11))
        assertTrue(visible.bitmap.width == 16)
        assertNull(previews.peek(changed, 11))
        assertNull(previews.peek(cover.copy(request = request.copy(objectId = UUID.randomUUID())), 11))
        assertNull(previews.peek(cover, 3_600_010))
        previews.invalidateOtherVersion(changed)
        assertTrue(visible.revoked)
        assertNull(previews.peek(cover, 11))
    }

    @Test fun expiredOrRevokedProofNeverAuthorizesOfflineRead() {
        store.confirm("one", "v1", 10)
        assertTrue(store.trustedAt("one", "v1", 11) == 10L)
        assertNull(store.trustedAt("two", "v1", 11))
        assertNull(store.trustedAt("one", "v1", 3_600_010))
        store.confirm("one", "v2", 12)
        assertNull(store.trustedAt("one", "v1", 13))
        store.revoke("one")
        assertNull(store.trustedAt("one", "v2", 13))
    }

    @Test fun integrityBudgetAndFailedWritesAreCacheMisses() {
        store.save("a", image)
        assertArrayEquals(image.bytes, store.load("a")?.bytes)
        directory.listFiles()!!.single { it.length() == 3200L }.writeBytes(ByteArray(3200))
        assertNull(store.load("a"))
        store.save("a", image)
        assertArrayEquals(image.bytes, store.load("a")?.bytes)
        store.save("huge", EncodedCover(ByteArray(9000), "image/png"))
        assertNull(store.load("huge"))
        val file = File.createTempFile("full", ".tmp", context.cacheDir)
        val unwritable = CoverStorage({ file.resolve("child") })
        unwritable.save("image", image)
        assertNull(unwritable.load("image"))
    }

    @Test fun leastRecentlyUsedVersionsAreEvictedOnDiskAndInMemory() {
        store.save("old", image)
        store.save("used", image)
        store.load("old")
        store.save("new", image)
        for (attempt in 1..100) {
            if (directory.listFiles()!!.count { it.length() == 3200L } <= 2) break
            Thread.sleep(20)
        }
        assertNull(store.load("used"))
        assertArrayEquals(image.bytes, store.load("old")?.bytes)
        val a = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val b = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        store.remember("v/1", a)
        store.remember("v/2", b)
        assertSame(a, store.bitmap("v/1"))
        store.remember("v/3", Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        assertNull(store.bitmap("v/2"))
        store.discard("v")
        assertNull(store.bitmap("v/1"))
        assertFalse(a.isRecycled)
    }
}
