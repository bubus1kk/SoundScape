package com.soundscape.app.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Exercises a populated version-two database and the new account partitions. */
class Migration2To3Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "offline-migration-${UUID.randomUUID()}.db"
    @get:Rule val helper = MigrationTestHelper(instrumentation, SoundScapeDatabase::class.java, emptyList(),
        FrameworkSQLiteOpenHelperFactory())
    @After fun cleanup() { context.deleteDatabase(name) }

    @Test fun filledVersionTwoPreservesPageAndDiaryDraft() = runBlocking {
        val id = UUID.randomUUID().toString()
        helper.createDatabase(name, 2).use { old ->
            old.execSQL("INSERT INTO cache_queries VALUES ('guest','tracks',4)")
            old.execSQL("INSERT INTO cache_pages VALUES ('guest','tracks','track',0,20,4,1234,0)")
            old.execSQL("INSERT INTO cached_tracks VALUES ('guest','$id','Track','Author',120000,'IN_APP')")
            old.execSQL("INSERT INTO track_page_items VALUES ('guest','tracks',0,20,0,'$id')")
            old.execSQL(
                """INSERT INTO diary_drafts VALUES
                   ('device_local','$id','Draft',NULL,NULL,NULL,NULL,'Body',NULL,'PRIVATE',12,34,2)""",
            )
            old.execSQL("INSERT INTO diary_draft_tracks VALUES ('device_local','$id',0,'$id')")
        }
        helper.runMigrationsAndValidate(name, 3, true).close()
        val database = Room.databaseBuilder(context, SoundScapeDatabase::class.java, name).addMigrations(MIGRATION_1_2, MIGRATION_3_4).build()
        try {
            assertEquals(1234L, database.cacheDao().publicTrack(id)?.refreshedAt)
            val draft = checkNotNull(database.diaryDraftDao().snapshot("device_local", id))
            assertEquals(2L, draft.draft.revision)
            assertEquals(id, draft.tracks.single().trackId)

            val history = database.listeningHistoryDao()
            history.setPreference(ListeningPreferenceEntity("first", false))
            history.record("first", id, id, 12)
            history.record("second", id, id, 12)
            history.record("second", id, id, 13)
            assertTrue(history.list("first", 10, 0).isEmpty())
            assertEquals(12L, history.list("second", 10, 0).single().playedAt)
            history.delete("first", id)
            assertEquals(1, history.list("second", 10, 0).size)
        } finally { database.close() }
    }
}
