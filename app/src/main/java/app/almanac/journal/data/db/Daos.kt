package app.almanac.journal.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface EntryDao {
    @Transaction
    @Query("SELECT * FROM entries WHERE date = :date AND deletedAt IS NULL ORDER BY createdAt DESC")
    fun observeForDate(date: String): Flow<List<EntryWithTags>>

    @Query("SELECT DISTINCT date FROM entries WHERE date LIKE :yearMonthPrefix AND deletedAt IS NULL")
    fun observeDatesForMonth(yearMonthPrefix: String): Flow<List<String>>

    @Query("SELECT * FROM entries WHERE substr(date, 6, 5) = :monthDay AND substr(date, 1, 4) != :excludeYear AND deletedAt IS NULL ORDER BY date DESC")
    fun observeOnThisDay(monthDay: String, excludeYear: String): Flow<List<EntryEntity>>

    @Transaction
    @Query("SELECT * FROM entries WHERE deletedAt IS NULL ORDER BY date DESC, updatedAt DESC")
    fun observeAllActive(): Flow<List<EntryWithTags>>

    @Transaction
    @Query("SELECT * FROM entries WHERE deletedAt IS NULL ORDER BY date DESC, updatedAt DESC")
    suspend fun getAllActive(): List<EntryWithTags>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun getRaw(id: String): EntryEntity?

    @Transaction
    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun getWithTags(id: String): EntryWithTags?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: EntryEntity)

    @Query("DELETE FROM entry_tags WHERE entryId = :entryId")
    suspend fun clearTags(entryId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTags(tags: List<EntryTagEntity>)

    @Query("SELECT tag FROM entry_tags WHERE entryId = :entryId ORDER BY tag ASC")
    suspend fun getTags(entryId: String): List<String>

    @Query("SELECT DISTINCT t.tag FROM entry_tags t INNER JOIN entries e ON e.id = t.entryId WHERE e.deletedAt IS NULL ORDER BY t.tag ASC")
    fun observeAllActiveTags(): Flow<List<String>>

    @RawQuery(observedEntities = [EntryEntity::class, EntryTagEntity::class])
    fun searchFts(query: SupportSQLiteQuery): Flow<List<EntryEntity>>
}

@Dao
interface InkBlobDao {
    @Query("SELECT * FROM ink_blobs WHERE fingerprint = :fingerprint")
    suspend fun get(fingerprint: String): InkBlobEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(blob: InkBlobEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(blob: InkBlobEntity)

    @Query("SELECT * FROM ink_blobs WHERE syncedToServer = 0")
    suspend fun unsynced(): List<InkBlobEntity>

    @Query("UPDATE ink_blobs SET syncedToServer = :synced WHERE fingerprint = :fingerprint")
    suspend fun setSynced(fingerprint: String, synced: Boolean)
}

@Dao
interface OpenLoopDao {
    @Query("SELECT * FROM open_loops WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<OpenLoopEntity>>

    @Query("SELECT * FROM open_loops WHERE status = :status AND deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeByStatus(status: String): Flow<List<OpenLoopEntity>>

    @Query("SELECT * FROM open_loops WHERE id = :id")
    suspend fun get(id: String): OpenLoopEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(loop: OpenLoopEntity)
}

@Dao
interface ReviewDao {
    @Query("SELECT * FROM reviews WHERE deletedAt IS NULL ORDER BY periodKey DESC, updatedAt DESC")
    fun observeAll(): Flow<List<ReviewEntity>>

    @Query("SELECT * FROM reviews WHERE id = :id")
    suspend fun get(id: String): ReviewEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(review: ReviewEntity)
}

@Dao
interface ProposalDao {
    @Query("SELECT * FROM proposals ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ProposalEntity>>

    @Query("SELECT * FROM proposals WHERE status = 'pending' ORDER BY createdAt DESC")
    fun observePending(): Flow<List<ProposalEntity>>

    @Query("SELECT * FROM proposals WHERE id = :id")
    suspend fun get(id: String): ProposalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(proposal: ProposalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(proposals: List<ProposalEntity>)

    @Query("UPDATE proposals SET status = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setStatus(id: String, status: String, updatedAt: Long)
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_outbox ORDER BY createdAt ASC")
    suspend fun pendingOutbox(): List<SyncOutboxEntity>

    @Query("SELECT COUNT(*) FROM sync_outbox")
    fun observeOutboxCount(): Flow<Int>

    @Query("SELECT * FROM sync_outbox WHERE entityType = :entityType AND entityId = :entityId LIMIT 1")
    suspend fun findOutbox(entityType: String, entityId: String): SyncOutboxEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOutbox(item: SyncOutboxEntity)

    @Query("DELETE FROM sync_outbox WHERE mutationId = :mutationId")
    suspend fun deleteOutboxByMutationId(mutationId: String)

    @Query("DELETE FROM sync_outbox WHERE entityType = :entityType AND entityId = :entityId")
    suspend fun deleteOutboxForEntity(entityType: String, entityId: String)

    @Query("UPDATE sync_outbox SET attempts = attempts + 1, lastError = :error WHERE mutationId = :mutationId")
    suspend fun markOutboxAttempt(mutationId: String, error: String?)

    @Query("SELECT * FROM sync_state WHERE id = 1")
    suspend fun getSyncState(): SyncStateEntity?

    @Query("SELECT * FROM sync_state WHERE id = 1")
    fun observeSyncState(): Flow<SyncStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: SyncStateEntity)
}
