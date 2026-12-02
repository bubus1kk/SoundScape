package com.soundscape.app.core.data.offline

import com.soundscape.app.core.database.SyncDependencyEntity
import com.soundscape.app.core.database.SyncOperationDao
import com.soundscape.app.core.database.SyncOperationEntity
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.ShareKind
import java.util.UUID

internal suspend fun SyncOperationDao.insertWithDependencies(row: SyncOperationEntity, edit: OfflineEdit) {
    val sequence = insert(row)
    val parents = edit.parents().distinct()
    if (parents.isNotEmpty()) insertDependencies(parents.map { (kind, id) ->
        SyncDependencyEntity(sequence, kind.name, id.toString())
    })
}

private fun OfflineEdit.parents(): List<Pair<ShareKind, UUID>> = when (this) {
    is OfflineEdit.Diary -> listOfNotNull(input.musicPinId?.let { ShareKind.MUSIC_PIN to it })
    is OfflineEdit.Journey -> buildList {
        input.playlistId?.let { add(ShareKind.PLAYLIST to it) }
        input.stops.filter { it.kind == JourneyStopKind.PIN }.forEach { add(ShareKind.MUSIC_PIN to it.id) }
    }
    else -> emptyList()
}
