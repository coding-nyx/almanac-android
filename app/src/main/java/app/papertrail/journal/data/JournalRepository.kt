package app.papertrail.journal.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** All operations are synchronous: callers should use their IO executor, not the UI thread. */
class JournalRepository(context: Context) : Closeable {
    private val helper = Database(context.applicationContext)

    @Synchronized
    fun listPages(date: String? = null): List<JournalPage> {
        if (date != null) JournalBackup.validateDate(date)
        return readSnapshot { db -> queryPages(db, date) }
    }

    @Synchronized
    fun listDates(): List<String> = helper.readableDatabase.rawQuery(
        "SELECT DISTINCT date FROM pages ORDER BY date DESC", null
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    @Synchronized
    fun getPage(id: String): JournalPage? = readSnapshot { db -> findPage(db, id) }

    /** Returns only after SQLite commits. A failed write throws; callers must retain unsaved edits. */
    @Synchronized
    fun savePage(page: JournalPage) {
        JournalBackup.validatePage(page)
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            writePage(db, page, replace = true)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun deletePage(id: String): Boolean = helper.writableDatabase.delete("pages", "id = ?", arrayOf(id)) > 0

    /** Does not close the caller's stream. */
    @Synchronized
    fun exportBackup(output: OutputStream) {
        val encoded = JournalBackup.encode(readSnapshot { db -> queryPages(db, null) })
        output.write(encoded.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    /** Fully validates first, then imports all pages in a single rollback-safe transaction. */
    @Synchronized
    fun importBackup(input: InputStream): ImportResult {
        val pages = JournalBackup.decode(input)
        val db = helper.writableDatabase
        var imported = 0
        var skipped = 0
        var conflicts = 0
        db.beginTransaction()
        try {
            for (page in pages) {
                val existing = findPage(db, page.id)
                if (existing == page || (existing != null && containsEquivalentPage(db, page))) {
                    skipped++
                    continue
                }
                val incoming = if (existing == null) page else {
                    conflicts++
                    var id: String
                    do { id = UUID.randomUUID().toString() } while (findPage(db, id) != null)
                    page.copy(id = id)
                }
                writePage(db, incoming, replace = false)
                imported++
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return ImportResult(imported, skipped, conflicts)
    }

    @Synchronized
    override fun close() = helper.close()

    /** Metadata and chunks must come from one snapshot, even across separate repository instances. */
    private fun <T> readSnapshot(read: (SQLiteDatabase) -> T): T {
        val db = helper.readableDatabase
        db.beginTransactionNonExclusive()
        try {
            val result = read(db)
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    private fun queryPages(db: SQLiteDatabase, date: String?): List<JournalPage> = db.query(
        "pages", null, if (date == null) null else "date = ?", date?.let { arrayOf(it) },
        null, null, "updated_at DESC, id ASC"
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(readPage(db, cursor)) } }

    private fun findPage(db: SQLiteDatabase, id: String): JournalPage? = db.query(
        "pages", null, "id = ?", arrayOf(id), null, null, null, "1"
    ).use { if (it.moveToFirst()) readPage(db, it) else null }

    /** A prior conflict copy has a new ID but identical content; importing again must be idempotent. */
    private fun containsEquivalentPage(db: SQLiteDatabase, page: JournalPage): Boolean = db.query(
        "pages", null, "date = ? AND title = ? AND created_at = ? AND updated_at = ?",
        arrayOf(page.date, page.title, page.createdAt.toString(), page.updatedAt.toString()),
        null, null, null
    ).use { cursor ->
        var found = false
        while (!found && cursor.moveToNext()) found = readPage(db, cursor).copy(id = page.id) == page
        found
    }

    private fun readPage(db: SQLiteDatabase, cursor: Cursor): JournalPage {
        fun string(name: String) = cursor.getString(cursor.getColumnIndexOrThrow(name))
        fun long(name: String) = cursor.getLong(cursor.getColumnIndexOrThrow(name))
        val id = string("id")
        val bytes = ByteArrayOutputStream()
        db.query("page_chunks", arrayOf("chunk_index", "payload"), "page_id = ?", arrayOf(id),
            null, null, "chunk_index ASC").use { chunks ->
            var expected = 0
            while (chunks.moveToNext()) {
                check(chunks.getInt(0) == expected++) { "Journal page content is incomplete." }
                bytes.write(chunks.getBlob(1))
            }
            check(expected > 0) { "Journal page content is missing." }
        }
        val payload = JSONObject(bytes.toString("UTF-8"))
        return JournalPage(id, string("date"), string("title"), payload.getString("text"),
            JournalBackup.strokesFromJson(payload.getJSONArray("strokes")), long("created_at"), long("updated_at"),
            JournalBackup.transcriptFromJson(payload))
    }

    /** Keep every cursor row far below Android's device-dependent CursorWindow capacity. */
    private fun writePage(db: SQLiteDatabase, page: JournalPage, replace: Boolean) {
        val metadata = ContentValues().apply {
            put("id", page.id); put("date", page.date); put("title", page.title)
            put("created_at", page.createdAt); put("updated_at", page.updatedAt)
        }
        if (replace) {
            // Explicit deletion plus insertion is safe inside the surrounding transaction.
            // The foreign key deletes the old chunks; rollback restores both old metadata and chunks.
            db.delete("pages", "id = ?", arrayOf(page.id))
        }
        db.insertOrThrow("pages", null, metadata)
        val payload = JSONObject().put("text", page.text)
            .put("strokes", JournalBackup.strokesToJson(page.strokes))
            .apply { page.transcript?.let { put("transcript", JournalBackup.transcriptToJson(it)) } }.toString().toByteArray(Charsets.UTF_8)
        val chunkSize = 128 * 1024
        var offset = 0
        var index = 0
        while (offset < payload.size) {
            val end = minOf(offset + chunkSize, payload.size)
            db.insertOrThrow("page_chunks", null, ContentValues().apply {
                put("page_id", page.id)
                put("chunk_index", index++)
                put("payload", payload.copyOfRange(offset, end))
            })
            offset = end
        }
    }

    private class Database(context: Context) : SQLiteOpenHelper(context, "papertrail.db", null, 1) {
        init { setWriteAheadLoggingEnabled(true) }
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.setForeignKeyConstraintsEnabled(true)
            // FULL sync makes committed journal writes durable even with WAL enabled.
            db.execSQL("PRAGMA synchronous = FULL")
        }
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE pages (
                id TEXT PRIMARY KEY NOT NULL,
                date TEXT NOT NULL,
                title TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )""")
            db.execSQL("CREATE INDEX pages_date_updated ON pages(date, updated_at DESC)")
            db.execSQL("""CREATE TABLE page_chunks (
                page_id TEXT NOT NULL REFERENCES pages(id) ON DELETE CASCADE,
                chunk_index INTEGER NOT NULL,
                payload BLOB NOT NULL,
                PRIMARY KEY (page_id, chunk_index)
            )""")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Never silently drop journal content on a future unsupported schema transition.
            error("Missing journal migration from $oldVersion to $newVersion")
        }
    }
}
