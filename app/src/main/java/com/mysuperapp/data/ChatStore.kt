package com.mysuperapp.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.mysuperapp.advisor.Turn
import java.io.File

data class ChatSummary(val id: Long, val title: String)

data class ChatExchange(
    val id: Long,
    val question: String,
    val answer: String? = null,
    val error: Boolean = false,
    val via: String? = null,
) {
    fun completedTurn(): Turn? = answer?.takeUnless { error }?.let { Turn(question, it) }
}

/** The transcript stays in app-private storage and is excluded from Android backup. */
class ChatStore(context: Context) : SQLiteOpenHelper(
    context, File(context.noBackupFilesDir, "adviser.db").absolutePath, null, 1,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE chats (
                id INTEGER PRIMARY KEY, title TEXT NOT NULL, opened_at INTEGER NOT NULL
            )""",
        )
        db.execSQL(
            """CREATE TABLE exchanges (
                id INTEGER PRIMARY KEY, chat_id INTEGER NOT NULL, question TEXT NOT NULL,
                answer TEXT, error INTEGER NOT NULL DEFAULT 0, via TEXT
            )""",
        )
        db.execSQL("CREATE INDEX exchanges_by_chat ON exchanges(chat_id, id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun chats(): List<ChatSummary> = readableDatabase.rawQuery(
        "SELECT id, title FROM chats ORDER BY opened_at DESC, id DESC", null,
    ).use { cursor ->
        buildList { while (cursor.moveToNext()) add(ChatSummary(cursor.getLong(0), cursor.getString(1))) }
    }

    fun exchanges(chatId: Long): List<ChatExchange> = readableDatabase.rawQuery(
        "SELECT id, question, answer, error, via FROM exchanges WHERE chat_id = ? ORDER BY id",
        arrayOf(chatId.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(ChatExchange(cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                    cursor.getInt(3) != 0, cursor.getString(4)))
            }
        }
    }

    fun markOpened(chatId: Long) {
        writableDatabase.update("chats", ContentValues().apply {
            put("opened_at", System.currentTimeMillis())
        }, "id = ?", arrayOf(chatId.toString()))
    }

    fun addQuestion(chatId: Long?, question: String): Pair<Long, ChatExchange> {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = chatId ?: db.insertOrThrow("chats", null, ContentValues().apply {
                put("title", question.lineSequence().first().take(120))
                put("opened_at", System.currentTimeMillis())
            })
            if (chatId != null) markOpened(id)
            val exchangeId = db.insertOrThrow("exchanges", null, ContentValues().apply {
                put("chat_id", id)
                put("question", question)
            })
            db.setTransactionSuccessful()
            return id to ChatExchange(exchangeId, question)
        } finally {
            db.endTransaction()
        }
    }

    fun saveAnswer(exchange: ChatExchange) {
        check(writableDatabase.update("exchanges", ContentValues().apply {
            put("answer", exchange.answer)
            put("error", if (exchange.error) 1 else 0)
            put("via", exchange.via)
        }, "id = ?", arrayOf(exchange.id.toString())) == 1)
    }
}
