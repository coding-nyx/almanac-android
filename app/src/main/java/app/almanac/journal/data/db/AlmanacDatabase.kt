package app.almanac.journal.data.db

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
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
        SoulRecordEntity::class,
        ExternalLinkEntity::class,
        VaultKeyringEntity::class,
        VaultItemEntity::class,
        VaultBlobEntity::class,
        ConnectorSnapshotEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class AlmanacDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao
    abstract fun inkBlobDao(): InkBlobDao
    abstract fun openLoopDao(): OpenLoopDao
    abstract fun reviewDao(): ReviewDao
    abstract fun proposalDao(): ProposalDao
    abstract fun syncDao(): SyncDao
    abstract fun soulRecordDao(): SoulRecordDao
    abstract fun externalLinkDao(): ExternalLinkDao
    abstract fun vaultDao(): VaultDao
    abstract fun connectorSnapshotDao(): ConnectorSnapshotDao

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

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `soul_records` (
                        `id` TEXT NOT NULL,
                        `domain` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `scope` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `bodyMarkdown` TEXT NOT NULL,
                        `attributesJson` TEXT NOT NULL,
                        `tagsJson` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `confidence` TEXT NOT NULL,
                        `pinned` INTEGER NOT NULL,
                        `aiVisibility` TEXT NOT NULL,
                        `effectiveFrom` TEXT,
                        `effectiveTo` TEXT,
                        `conflictOfId` TEXT,
                        `contentRev` INTEGER NOT NULL,
                        `metaRev` INTEGER NOT NULL,
                        `serverRevision` INTEGER NOT NULL,
                        `baseRevision` INTEGER NOT NULL,
                        `dirtyChannels` TEXT NOT NULL,
                        `syncState` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_soul_records_domain_scope` ON `soul_records` (`domain`, `scope`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_soul_records_pinned` ON `soul_records` (`pinned`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `external_links` (
                        `id` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `app` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `externalId` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `urlPath` TEXT NOT NULL,
                        `metadataJson` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `syncState` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_external_links_sourceType_sourceId` ON `external_links` (`sourceType`, `sourceId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_external_links_app_entityType` ON `external_links` (`app`, `entityType`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_keyring` (
                        `id` INTEGER NOT NULL,
                        `version` INTEGER NOT NULL,
                        `kdf` TEXT NOT NULL,
                        `kdfIterations` INTEGER NOT NULL,
                        `saltB64` TEXT NOT NULL,
                        `wrappedVmkB64` TEXT NOT NULL,
                        `vmkNonceB64` TEXT NOT NULL,
                        `keyCheckB64` TEXT NOT NULL,
                        `keyCheckNonceB64` TEXT NOT NULL,
                        `recoverySaltB64` TEXT NOT NULL,
                        `recoveryWrappedVmkB64` TEXT NOT NULL,
                        `recoveryNonceB64` TEXT NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `syncState` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_items` (
                        `id` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `scope` TEXT NOT NULL,
                        `starred` INTEGER NOT NULL,
                        `expiresOn` TEXT,
                        `encryptedEnvelopeJson` TEXT NOT NULL,
                        `attachmentFingerprintsJson` TEXT NOT NULL,
                        `conflictOfId` TEXT,
                        `revision` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `syncState` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vault_items_category` ON `vault_items` (`category`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_blobs` (
                        `sha256` TEXT NOT NULL,
                        `localPath` TEXT NOT NULL,
                        `byteSize` INTEGER NOT NULL,
                        `syncedToServer` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`sha256`)
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `connector_snapshots` (
                        `app` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `summaryJson` TEXT NOT NULL,
                        `errorMessage` TEXT,
                        `fetchedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`app`)
                    )
                    """.trimIndent(),
                )

                installSoulFts(db)
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `entries` ADD COLUMN `authorType` TEXT NOT NULL DEFAULT 'human'")
                db.execSQL("ALTER TABLE `entries` ADD COLUMN `authorName` TEXT")
                db.execSQL("ALTER TABLE `entries` ADD COLUMN `referencedEntryIdsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_authorType_date` ON `entries` (`authorType`, `date`)")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `external_links` ADD COLUMN `relation` TEXT NOT NULL DEFAULT 'related'")
            }
        }

        fun build(context: Context): AlmanacDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AlmanacDatabase::class.java,
                DB_NAME,
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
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
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .addCallback(AlmanacDbCallback)
                .build()
    }
}

internal fun installSoulFts(db: SupportSQLiteDatabase) {
    try {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS soul_records_fts USING fts5(
                record_id UNINDEXED,
                title,
                summary,
                body_md,
                tokenize='unicode61 remove_diacritics 2'
            )
            """.trimIndent(),
        )
    } catch (_: SQLiteException) {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS soul_records_fts USING fts4(
                record_id,
                title,
                summary,
                body_md,
                notindexed=record_id,
                tokenize=unicode61
            )
            """.trimIndent(),
        )
    }
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS soul_records_ai AFTER INSERT ON soul_records
        WHEN new.deletedAt IS NULL BEGIN
            INSERT INTO soul_records_fts(record_id, title, summary, body_md)
            VALUES (new.id, new.title, new.summary, new.bodyMarkdown);
        END
        """.trimIndent(),
    )
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS soul_records_au AFTER UPDATE ON soul_records BEGIN
            DELETE FROM soul_records_fts WHERE record_id = old.id;
            INSERT INTO soul_records_fts(record_id, title, summary, body_md)
            SELECT new.id, new.title, new.summary, new.bodyMarkdown
            WHERE new.deletedAt IS NULL;
        END
        """.trimIndent(),
    )
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS soul_records_ad AFTER DELETE ON soul_records BEGIN
            DELETE FROM soul_records_fts WHERE record_id = old.id;
        END
        """.trimIndent(),
    )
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
        installSoulFts(db)
    }
}
