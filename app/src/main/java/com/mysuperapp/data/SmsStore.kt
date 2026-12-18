package com.mysuperapp.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.mysuperapp.parser.RawSms
import java.time.LocalDate

/**
 * Keeps a private copy of bank SMS only (nothing else from the inbox), so history survives
 * even if messages are deleted from the phone's SMS app. Raw text is stored and parsed on each
 * load, so parser improvements apply to all old messages automatically.
 */
class SmsStore private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "messages.db", null, 4) {

    /** [inboxId] is this phone's inbox _id; null for messages restored from a backup or another phone. */
    data class Row(val inboxId: Long?, val sender: String, val body: String, val receivedAt: Long)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE messages (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 inbox_id INTEGER UNIQUE,
                 sender TEXT NOT NULL,
                 body TEXT NOT NULL,
                 received_at INTEGER NOT NULL)"""
        )
        onUpgrade(db, 1, 4)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("CREATE INDEX IF NOT EXISTS messages_received ON messages(received_at)")
        if (oldVersion < 3) db.execSQL(
            """CREATE TABLE IF NOT EXISTS goals (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 title TEXT NOT NULL,
                 amount TEXT NOT NULL,
                 deadline INTEGER,
                 note TEXT NOT NULL DEFAULT '',
                 created_at INTEGER NOT NULL,
                 done_at INTEGER)"""
        )
        if (oldVersion < 4) {
            db.execSQL(
                """CREATE TABLE bills (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, amount TEXT,
                    due INTEGER NOT NULL, recurrence TEXT NOT NULL, reminder_days INTEGER,
                    billing_day INTEGER NOT NULL, paid INTEGER NOT NULL, notified INTEGER NOT NULL
                )""",
            )
            db.execSQL("CREATE TABLE review_decisions (id TEXT PRIMARY KEY, decision TEXT NOT NULL)")
        }
    }

    fun bills(): List<Bill> = readableDatabase.query(
        "bills", arrayOf("id", "name", "amount", "due", "recurrence", "reminder_days", "billing_day", "paid", "notified"),
        null, null, null, null, "paid, due, id",
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                Bill(c.getLong(0), c.getString(1), c.getString(2)?.toBigDecimalOrNull(), LocalDate.ofEpochDay(c.getLong(3)),
                    BillRepeat.valueOf(c.getString(4)), if (c.isNull(5)) null else c.getInt(5), c.getInt(6),
                    c.getInt(7) != 0, c.getInt(8) != 0),
            )
        }
    }

    fun saveBill(bill: Bill, previous: Bill? = null): Long {
        val values = ContentValues().apply {
            put("name", bill.name)
            put("amount", bill.amount?.toPlainString())
            put("due", bill.due.toEpochDay())
            put("recurrence", bill.repeat.name)
            put("reminder_days", bill.reminderDays)
            put("billing_day", bill.billingDay)
            put("paid", bill.paid)
            put("notified", bill.notified)
        }
        if (bill.id == 0L) return writableDatabase.insertOrThrow("bills", null, values)
        val where = if (previous == null) "id = ?" else "id = ? AND due = ? AND paid = 0"
        val args = if (previous == null) arrayOf(bill.id.toString()) else
            arrayOf(bill.id.toString(), previous.due.toEpochDay().toString())
        writableDatabase.update("bills", values, where, args)
        return bill.id
    }

    fun deleteBill(id: Long) {
        writableDatabase.delete("bills", "id = ?", arrayOf(id.toString()))
    }

    fun setBillNotified(bill: Bill, notified: Boolean): Boolean =
        writableDatabase.update("bills", ContentValues().apply { put("notified", notified) },
            "id = ? AND due = ? AND reminder_days = ? AND paid = 0 AND notified = ?",
            arrayOf(bill.id.toString(), bill.due.toEpochDay().toString(), bill.reminderDays.toString(),
                if (notified) "0" else "1")) == 1

    fun reviewDecisions(): Map<String, String> =
        readableDatabase.query("review_decisions", arrayOf("id", "decision"), null, null, null, null, null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }

    fun setReviewDecision(id: String, decision: String?) {
        if (decision == null) {
            writableDatabase.delete("review_decisions", "id = ?", arrayOf(id))
        } else {
            writableDatabase.insertWithOnConflict("review_decisions", null, ContentValues().apply {
                put("id", id)
                put("decision", decision)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    // ---------------------------------------------------------------- goals

    fun goals(): List<Goal> =
        readableDatabase.rawQuery(
            "SELECT id, title, amount, deadline, note, created_at, done_at FROM goals ORDER BY done_at IS NOT NULL, " +
                "COALESCE(deadline, 99999999), created_at", null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Goal(
                        id = c.getLong(0), title = c.getString(1),
                        amount = c.getString(2).toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO,
                        deadline = if (c.isNull(3)) null else java.time.LocalDate.ofEpochDay(c.getLong(3)),
                        note = c.getString(4), createdAt = c.getLong(5),
                        doneAt = if (c.isNull(6)) null else c.getLong(6),
                    )
                )
            }
        }

    private fun goalValues(g: Goal) = ContentValues().apply {
        put("title", g.title)
        put("amount", g.amount.toPlainString())
        if (g.deadline != null) put("deadline", g.deadline.toEpochDay()) else putNull("deadline")
        put("note", g.note)
        put("created_at", g.createdAt)
        if (g.doneAt != null) put("done_at", g.doneAt) else putNull("done_at")
    }

    fun saveGoal(g: Goal): Long =
        if (g.id == 0L) writableDatabase.insert("goals", null, goalValues(g))
        else {
            writableDatabase.update("goals", goalValues(g), "id = ?", arrayOf(g.id.toString())); g.id
        }

    fun deleteGoal(id: Long) {
        writableDatabase.delete("goals", "id = ?", arrayOf(id.toString()))
    }

    /** For restore: adds goals not already present (same title and creation time). */
    fun mergeGoals(list: List<Goal>): Int {
        val have = goals().map { it.title to it.createdAt }.toSet()
        return list.filter { (it.title to it.createdAt) !in have }.onEach { saveGoal(it.copy(id = 0)) }.size
    }

    /**
     * Stores new messages; returns how many were new. A message is the same if sender, time and text
     * match, whatever its inbox id, so restoring a backup or re-reading the inbox never duplicates.
     */
    fun insert(rows: List<Row>): Int {
        if (rows.isEmpty()) return 0
        val db = writableDatabase
        var added = 0
        db.beginTransaction()
        try {
            for (r in rows) {
                val existing = db.rawQuery(
                    "SELECT id, inbox_id FROM messages WHERE received_at = ? AND sender = ? AND body = ? LIMIT 1",
                    arrayOf(r.receivedAt.toString(), r.sender, r.body),
                ).use { c -> if (c.moveToFirst()) c.getLong(0) to (if (c.isNull(1)) null else c.getLong(1)) else null }
                if (existing != null) {
                    // Re-link a restored copy to this phone's inbox id, so incremental sync keeps working.
                    if (existing.second == null && r.inboxId != null) {
                        val v = ContentValues().apply { put("inbox_id", r.inboxId) }
                        db.updateWithOnConflict("messages", v, "id = ?", arrayOf(existing.first.toString()),
                            SQLiteDatabase.CONFLICT_IGNORE)
                    }
                    continue
                }
                val values = ContentValues().apply {
                    if (r.inboxId != null) put("inbox_id", r.inboxId) else putNull("inbox_id")
                    put("sender", r.sender)
                    put("body", r.body)
                    put("received_at", r.receivedAt)
                }
                var id = db.insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                if (id == -1L && r.inboxId != null) {
                    // Inbox id taken by a different message (copied from another phone): keep both.
                    values.putNull("inbox_id")
                    id = db.insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                }
                if (id != -1L) added++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added
    }

    /** After a restore onto a (possibly different) phone: inbox ids no longer mean anything. */
    fun detachInboxIds() {
        writableDatabase.execSQL("UPDATE messages SET inbox_id = NULL")
    }

    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM messages", null).use { c ->
        if (c.moveToFirst()) c.getInt(0) else 0
    }
    fun maxInboxId(): Long =
        readableDatabase.rawQuery("SELECT COALESCE(MAX(inbox_id), 0) FROM messages", null).use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        }

    fun maxSmsId(): Long =
        readableDatabase.rawQuery("SELECT COALESCE(MAX(id), 0) FROM messages", null).use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        }

    fun all(): List<RawSms> =
        readableDatabase.rawQuery("SELECT id, sender, body, received_at FROM messages ORDER BY received_at", null)
            .use { c ->
                buildList(c.count) {
                    while (c.moveToNext()) add(RawSms(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
                }
            }

    companion object {
        @Volatile private var instance: SmsStore? = null

        fun get(ctx: Context): SmsStore =
            instance ?: synchronized(this) {
                instance ?: SmsStore(ctx.applicationContext).also { instance = it }
            }
    }
}
