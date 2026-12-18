package com.mysuperapp.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.mysuperapp.parser.Accounts
import com.mysuperapp.parser.Kind
import com.mysuperapp.parser.ParsedSms
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Exports the Review page (messages the parser doesn't understand) as one text file. */
object Exporter {
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")
    private val shown = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm")

    /** Same wording with different names/amounts/references -> same template. */
    internal fun template(body: String): String = body
        .replace(Regex("""https?://\S+"""), "URL")
        .replace(Regex("""\b(?=[A-Za-z]*\d)[A-Za-z0-9*]+\b"""), "#")      // numbers, refs, masked accounts
        .replace(Regex("""\b[A-Z][A-Za-z'’]+(?:\s+[A-Z][A-Za-z'’]+)+"""), "NAME")
        .replace(Regex("""#(?:[\s#,.*]*#)?"""), "#")
        .replace(Regex("""\s+"""), " ")
        .trim()

    fun buildText(review: List<ParsedSms>, other: List<ParsedSms>, zone: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder()
        sb.appendLine("My Superapp - unrecognized bank SMS export")
        sb.appendLine("Exported: ${LocalDateTime.now(zone).format(shown)}")
        sb.appendLine("Each format appears once, with how many messages use it.")
        sb.appendLine()
        section(sb, "UNRECOGNIZED FORMATS (have a balance, counted from the balance change)",
            review.filter { it.kind == Kind.UNRECOGNIZED }, zone)
        section(sb, "NO BALANCE IN MESSAGE (not counted)", other, zone)
        section(sb, "FROM PHONE NUMBERS (possible scams, not counted)",
            review.filter { it.kind == Kind.UNTRUSTED_SENDER }, zone)
        return sb.toString()
    }

    private fun section(sb: StringBuilder, title: String, msgs: List<ParsedSms>, zone: ZoneId) {
        val groups = msgs.groupBy { it.bank.label + "|" + template(it.sms.body) }
            .values.sortedByDescending { it.size }
        sb.appendLine("=".repeat(60))
        sb.appendLine("$title: ${groups.size} formats, ${msgs.size} messages")
        sb.appendLine("=".repeat(60))
        groups.forEachIndexed { i, g ->
            val first = g.minOf { it.occurredAt }
            val last = g.maxOf { it.occurredAt }
            val ex = g.maxBy { it.occurredAt }
            sb.appendLine()
            sb.appendLine("--- Format ${i + 1}: ${ex.bank.label}, ${g.size} message(s), " +
                "${fmt(first, zone)} to ${fmt(last, zone)}, sender ${g.map { it.sms.sender }.distinct().joinToString()}" +
                (ex.accountKey?.let { ", account ${Accounts.label(it)}" } ?: ""))
            sb.appendLine(ex.sms.body.trim())
        }
        sb.appendLine()
    }

    private fun fmt(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).format(shown)

    /**
     * Saves to Downloads (Android 10+) and opens the share sheet. Returns where it was saved.
     */
    fun saveAndShare(ctx: Context, text: String): String {
        val name = "my-superapp-unrecognized_${LocalDateTime.now().format(stamp)}.txt"
        var savedAt = "app storage"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                savedAt = "Downloads/$name"
            }
        }
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, name).apply { writeText(text) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Unrecognized bank SMS")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share export").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return savedAt
    }
}
