package app.almanac.journal.data.db

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        EntryEntity::class,
        EntryTagEntity::class,
        InkBlobEntity::class,
        OpenLoopEntity::class,
        ReviewEntity::class,
        ProposalEntity::class,
        SyncOutboxEntity::class,
        SyncStateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AlmanacDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao
    abstract fun inkBlobDao(): InkBlobDao
    abstract fun openLoopDao(): OpenLoopDao
    abstract fun reviewDao(): ReviewDao
    abstract fun proposalDao(): ProposalDao
    abstract fun syncDao(): SyncDao

    @Volatile
    internal var supportsFts5: Boolean? = null

    fun isFts5Supported(): Boolean {
        supportsFts5?.let { return it }
        val supported = runCatching {
            openHelper.readableDatabase.query(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='entries_fts'",
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.contains("fts5", ignoreCase = true) == true
                } else {
                    false
                }
            }
        }.getOrDefault(false)
        supportsFts5 = supported
        return supported
    }

    companion object {
        private const val DB_NAME = "almanac.db"

        fun build(context: Context): AlmanacDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AlmanacDatabase::class.java,
                DB_NAME,
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addCallback(AlmanacDbCallback)
                .build()

        fun buildInMemory(
            context: Context,
            executor: java.util.concurrent.Executor? = null,
        ): AlmanacDatabase =
            Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                AlmanacDatabase::class.java,
            )
                .allowMainThreadQueries()
                .apply {
                    if (executor != null) {
                        setQueryExecutor(executor)
                        setTransactionExecutor(executor)
                    }
                }
                .addCallback(AlmanacDbCallback)
                .build()
    }
}

private object AlmanacDbCallback : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        db.execSQL("PRAGMA synchronous = FULL")
        db.execSQL("PRAGMA foreign_keys = ON")
    }

    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        try {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS entries_fts USING fts5(
                    entry_id UNINDEXED,
                    title,
                    body_md,
                    transcript_text,
                    tokenize='unicode61 remove_diacritics 2'
                )
                """.trimIndent(),
            )
        } catch (_: SQLiteException) {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS entries_fts USING fts4(
                    entry_id,
                    title,
                    body_md,
                    transcript_text,
                    notindexed=entry_id,
                    tokenize=unicode61
                )
                """.trimIndent(),
            )
        }
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS entries_ai AFTER INSERT ON entries
            WHEN new.deletedAt IS NULL BEGIN
                INSERT INTO entries_fts(entry_id, title, body_md, transcript_text)
                VALUES (new.id, new.title, new.bodyMd, COALESCE(new.transcriptText, ''));
            END
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS entries_au AFTER UPDATE ON entries BEGIN
                DELETE FROM entries_fts WHERE entry_id = old.id;
                INSERT INTO entries_fts(entry_id, title, body_md, transcript_text)
                SELECT new.id, new.title, new.bodyMd, COALESCE(new.transcriptText, '')
                WHERE new.deletedAt IS NULL;
            END
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS entries_ad AFTER DELETE ON entries BEGIN
                DELETE FROM entries_fts WHERE entry_id = old.id;
            END
            """.trimIndent(),
        )
    }
}
