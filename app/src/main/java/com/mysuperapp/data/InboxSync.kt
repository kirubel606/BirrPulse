package com.mysuperapp.data

import android.content.Context
import android.provider.Telephony
import com.mysuperapp.parser.SmsParser

/** Copies bank SMS from the phone's inbox into [SmsStore]. */
object InboxSync {
    private val lock = Any()

    /** [full] re-reads the whole inbox (already-stored messages are skipped). Returns messages added. */
    fun sync(ctx: Context, store: SmsStore, full: Boolean = false): Int = synchronized(lock) {
        val since = if (full) 0L else store.maxInboxId()
        val rows = ArrayList<SmsStore.Row>()
        ctx.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf("_id", "address", "body", "date"),
            "_id > ?",
            arrayOf(since.toString()),
            "_id ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val body = c.getString(2) ?: continue
                val sender = c.getString(1) ?: ""
                if (!SmsParser.isRelevant(sender, body)) continue
                rows += SmsStore.Row(c.getLong(0), sender, body, c.getLong(3))
            }
        }
        store.insert(rows)
    }
}
