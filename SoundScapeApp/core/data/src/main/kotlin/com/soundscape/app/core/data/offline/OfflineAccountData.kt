package com.soundscape.app.core.data.offline

import androidx.room.withTransaction
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.sync.withLock

/** Removes device playback data that belongs to a server-confirmed deleted account. */
fun interface DeletedAccountPlayback {
    /** Retires the account's cached audio and saved playback state. */
    suspend fun purge(account: UUID)
}

/** Device-local cleanup for a completed server-side account deletion. */
class OfflineAccountData @Inject constructor(
    private val database: SoundScapeDatabase,
    private val metadata: OfflineMetadata,
    private val photos: DiaryDraftPhotoStore,
    private val playback: DeletedAccountPlayback,
) {
    /** Retires the account partition while leaving other local partitions available. */
    suspend fun purge(account: UUID) {
        val key = account.toString()
        metadata.deleteAccount(account)
        photos.mutex.withLock {
            database.withTransaction {
                database.syncOperationDao().deleteAccount(key)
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
