package com.soundscape.app.core.data.offline

import androidx.room.withTransaction
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.sync.withLock

fun interface DeletedAccountPlayback {
    suspend fun purge(account: UUID)
}

class OfflineAccountData @Inject constructor(
    private val database: SoundScapeDatabase,
    private val metadata: OfflineMetadata,
    private val photos: DiaryDraftPhotoStore,
    private val playback: DeletedAccountPlayback,
) {
    suspend fun purge(account: UUID) {
        val key = account.toString()
        metadata.deleteAccount(account)
        photos.mutex.withLock {
            database.withTransaction {
                database.entryEditDao().deleteAccount(key)
                database.offlineDraftDao().deleteScope(key)
                database.diaryDraftDao().deleteScope(key)
                database.listeningHistoryDao().clear(key)
                database.listeningHistoryDao().deletePreference(key)
            }
            photos.reconcile()
        }
        playback.purge(account)
    }
}
