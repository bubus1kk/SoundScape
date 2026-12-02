package com.soundscape.app.playback

import android.content.Context
import android.util.AtomicFile
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.core.domain.model.RepeatMode
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONArray
import org.json.JSONObject

internal data class PlaybackSnapshot(
    val account: UUID?,
    val queue: PlaybackQueue,
    val positionMs: Long,
    val tracks: Map<UUID, PlaybackTrack>,
)

internal interface PlaybackPersistence {
    fun read(): PlaybackSnapshot?
    fun write(snapshot: PlaybackSnapshot?)
}

@Singleton
internal class PlaybackStore @Inject constructor(@ApplicationContext context: Context) : PlaybackPersistence {
    private val file = AtomicFile(File(context.noBackupFilesDir, "playback-session.json"))
    private val retired = mutableSetOf<UUID>()

    @Synchronized
    override fun read(): PlaybackSnapshot? = runCatching {
        val root = JSONObject(file.readFully().decodeToString())
        val rows = root.getJSONArray("entries")
        val entries = List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            QueueEntry(UUID.fromString(row.getString("id")), UUID.fromString(row.getString("track")))
        }
        val shuffle = root.optJSONArray("shuffle")?.let { array ->
            List(array.length()) { UUID.fromString(array.getString(it)) }
        }
        val queue = PlaybackQueue(entries, root.text("current")?.let(UUID::fromString),
            RepeatMode.valueOf(root.getString("repeat")), shuffle)
        val tracks = entries.indices.associate { index ->
            val row = rows.getJSONObject(index)
            val id = entries[index].trackId
            id to PlaybackTrack(id, row.text("title"), row.text("artist"))
        }
        PlaybackSnapshot(root.text("account")?.let(UUID::fromString), queue,
            root.getLong("position").coerceAtLeast(0), tracks)
    }.getOrNull()

    @Synchronized
    override fun write(snapshot: PlaybackSnapshot?) {
        if (snapshot == null) file.delete()
        else if (snapshot.account?.let(retired::contains) != true) persist(snapshot)
    }

    private fun persist(snapshot: PlaybackSnapshot) {
        val stream = runCatching { file.startWrite() }.getOrNull() ?: return
        try {
            stream.write(snapshot.json().toString().encodeToByteArray())
            file.finishWrite(stream)
        } catch (_: java.io.IOException) {
            file.failWrite(stream)
        }
    }

    /** Deletes the matching snapshot and fences writes already queued by the player. */
    @Synchronized
    fun purge(account: UUID) {
        retired.add(account)
        if (read()?.account == account) file.delete()
    }

    private fun PlaybackSnapshot.json() = JSONObject().apply {
        put("account", account?.toString())
        put("current", queue.currentId?.toString())
        put("position", positionMs)
        put("repeat", queue.repeat.name)
        put("shuffle", queue.shuffleOrder?.let { order -> JSONArray(order.map(UUID::toString)) })
        put("entries", JSONArray(queue.entries.map { entry ->
            JSONObject().apply {
                put("id", entry.id.toString())
                put("track", entry.trackId.toString())
                put("title", tracks[entry.trackId]?.title)
                put("artist", tracks[entry.trackId]?.artist)
            }
        }))
    }

    private fun JSONObject.text(key: String): String? = optString(key).takeIf { !isNull(key) }
}
