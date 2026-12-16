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

/** Checks that legacy drafts remain editable without scheduling any network work. */
class Migration3To4Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "offline-migration-${UUID.randomUUID()}.db"
    @get:Rule val helper = MigrationTestHelper(instrumentation, SoundScapeDatabase::class.java, emptyList(),
        FrameworkSQLiteOpenHelperFactory())
    @After fun cleanup() { context.deleteDatabase(name) }

    @Test fun upgradeRetainsEditableDraftsAndUnpublishedDiaryEdits() = runBlocking {
        helper.createDatabase(name, 3).use { db ->
            db.execSQL("""INSERT INTO content_drafts VALUES ('a','pin','{}',10,3,7,'request',NULL)""")
            db.execSQL("""INSERT INTO content_draft_photos VALUES ('a','pin','photo',0,'file')""")
            db.execSQL("""INSERT INTO diary_drafts VALUES
                ('a','draft','Title',NULL,NULL,NULL,NULL,'Body',NULL,'PRIVATE',12,34,2,NULL,'old')""")
            db.execSQL("INSERT INTO diary_draft_tracks VALUES ('a','draft',0,'song')")
            for (status in listOf("retry", "completed")) {
                db.execSQL("""INSERT INTO sync_operations
                    (accountId,operationKey,objectId,kind,payload,expectedRevision,status,attemptCount,nextRunAt)
                    VALUES ('a','$status','$status','TRAVEL_EVENT','{"type":"diary"}',7,'$status',0,0)""")
            }
        }
        helper.runMigrationsAndValidate(name, 4, true, MIGRATION_3_4).close()
        val database = Room.databaseBuilder(context, SoundScapeDatabase::class.java, name).build()
        try {
            val dao = database.offlineDraftDao()
            val pin = checkNotNull(dao.get("a", "pin"))
            assertTrue(dao.save(pin.copy(revision = 4, requestKey = null), 3))
            assertEquals(7L, dao.get("a", "pin")?.serverRevision)
            assertEquals("file", database.offlineDraftPhotosDao().photos("a", "pin").single().fileName)
            val diary = database.diaryDraftDao()
            val draft = checkNotNull(diary.snapshot("a", "draft"))
            diary.save(draft.draft.copy(revision = 3, requestKey = null), draft.tracks, emptyList(), 2)
            assertEquals("song", diary.tracks("a", "draft").single().trackId)
            val edits = database.entryEditDao()
            assertEquals(7L, edits.get("a", "retry")?.expectedRevision)
            assertEquals(null, edits.get("a", "completed"))
            assertEquals(null, edits.get("b", "retry"))
        } finally { database.close() }
    }
}
