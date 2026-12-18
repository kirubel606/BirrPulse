package com.mysuperapp.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-encrypted backup of the stored bank SMS and settings, saved by the user wherever they
 * choose (e.g. Google Drive through the system file picker).
 *
 * File = "BPB1" | salt(16) | iv(12) | AES-256-GCM( gzip( payload ) ), key = PBKDF2-SHA256(password, salt).
 * Pure JVM code so it can be unit-tested.
 */
object Backup {
    data class Message(val sender: String, val body: String, val receivedAt: Long)

    data class Payload(
        val createdAt: Long,
        val messages: List<Message>,
        val tracked: Set<String>,
        val aliases: Map<String, String>,
        val setupDone: Boolean,
        val goals: List<Goal> = emptyList(),
    )

    class WrongPassword : Exception("Wrong password, or the file is damaged.")
    class NotABackup : Exception("This file is not a BirrPulse backup.")

    private val MAGIC = byteArrayOf('B'.code.toByte(), 'P'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte())
    private const val ITERATIONS = 120_000
    private const val VERSION = 2

    fun encrypt(p: Payload, password: CharArray, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        val sealed = cipher.doFinal(gzip(serialize(p)))
        return MAGIC + salt + iv + sealed
    }

    fun decrypt(file: ByteArray, password: CharArray): Payload {
        if (file.size < 4 + 16 + 12 + 16 || !file.copyOfRange(0, 4).contentEquals(MAGIC)) throw NotABackup()
        val salt = file.copyOfRange(4, 20)
        val iv = file.copyOfRange(20, 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        val plain = try {
            cipher.doFinal(file, 32, file.size - 32)
        } catch (e: AEADBadTagException) {
            throw WrongPassword()
        }
        return deserialize(gunzip(plain))
    }

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    private fun serialize(p: Payload): ByteArray {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { o ->
            o.writeInt(VERSION)
            o.writeLong(p.createdAt)
            o.writeBoolean(p.setupDone)
            o.writeInt(p.tracked.size); p.tracked.forEach { writeStr(o, it) }
            o.writeInt(p.aliases.size); p.aliases.forEach { (k, v) -> writeStr(o, k); writeStr(o, v) }
            o.writeInt(p.messages.size)
            p.messages.forEach { m -> writeStr(o, m.sender); writeStr(o, m.body); o.writeLong(m.receivedAt) }
            o.writeInt(p.goals.size)
            p.goals.forEach { g ->
                writeStr(o, g.title); writeStr(o, g.amount.toPlainString()); o.writeLong(g.deadline?.toEpochDay() ?: Long.MIN_VALUE)
                writeStr(o, g.note); o.writeLong(g.createdAt); o.writeLong(g.doneAt ?: Long.MIN_VALUE)
            }
        }
        return bos.toByteArray()
    }

    private fun deserialize(bytes: ByteArray): Payload = DataInputStream(ByteArrayInputStream(bytes)).use { i ->
        val version = i.readInt()
        if (version !in 1..VERSION) throw NotABackup()
        val createdAt = i.readLong()
        val setupDone = i.readBoolean()
        val tracked = (0 until i.readInt()).map { readStr(i) }.toSet()
        val aliases = (0 until i.readInt()).associate { readStr(i) to readStr(i) }
        val messages = (0 until i.readInt()).map { Message(readStr(i), readStr(i), i.readLong()) }
        val goals = if (version < 2) emptyList() else (0 until i.readInt()).map {
            val title = readStr(i)
            val amount = readStr(i).toBigDecimal()
            val deadline = i.readLong().takeIf { it != Long.MIN_VALUE }?.let { java.time.LocalDate.ofEpochDay(it) }
            val note = readStr(i)
            val created = i.readLong()
            val done = i.readLong().takeIf { it != Long.MIN_VALUE }
            Goal(0, title, amount, deadline, note, created, done)
        }
        Payload(createdAt, messages, tracked, aliases, setupDone, goals)
    }

    // Length-prefixed UTF-8 (writeUTF is limited to 64 KB).
    private fun writeStr(o: DataOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8); o.writeInt(b.size); o.write(b)
    }
    private fun readStr(i: DataInputStream): String {
        val n = i.readInt()
        require(n in 0..10_000_000) { "corrupt" }
        return ByteArray(n).also(i::readFully).toString(Charsets.UTF_8)
    }

    private fun gzip(b: ByteArray): ByteArray =
        ByteArrayOutputStream().also { bos -> GZIPOutputStream(bos).use { it.write(b) } }.toByteArray()
    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }
}
