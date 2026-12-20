package app.lifeos.security

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.lifeos.MainActivity
import app.lifeos.data.LifeDatabase
import app.lifeos.lifeApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted backup of everything in LIFE OS (database, settings, documents) to a file the user picks:
 * Google Drive, Downloads, a USB stick… The password never leaves the phone and isn't stored:
 * without it, the file can't be opened by anyone, Google included.
 *
 * File format: "LIFEOS-BACKUP-1" | salt(16) | iv(12) | AES-256-GCM( zip ), key = PBKDF2-HMAC-SHA256(password, salt, 210 000).
 */
object Backup {
    private val MAGIC = "LIFEOS-BACKUP-1".toByteArray()
    private const val ITER = 210_000
    const val MIN_PASSWORD = 6

    class WrongPassword : Exception("הסיסמה שגויה או שהקובץ פגום")
    class NotABackup : Exception("זה לא קובץ גיבוי של LIFE OS")

    internal fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(f.generateSecret(PBEKeySpec(password, salt, ITER, 256)).encoded, "AES")
    }

    internal fun encrypt(plain: ByteArray, password: CharArray): ByteArray {
        val rnd = SecureRandom(); val salt = ByteArray(16).also(rnd::nextBytes); val iv = ByteArray(12).also(rnd::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv)) }
        cipher.updateAAD(MAGIC)
        return MAGIC + salt + iv + cipher.doFinal(plain)
    }

    internal fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        if (data.size < MAGIC.size + 28 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw NotABackup()
        var o = MAGIC.size
        val salt = data.copyOfRange(o, o + 16); o += 16
        val iv = data.copyOfRange(o, o + 12); o += 12
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv)) }
        cipher.updateAAD(MAGIC)
        return try { cipher.doFinal(data, o, data.size - o) } catch (_: AEADBadTagException) { throw WrongPassword() }
    }

    private fun files(context: Context): List<Pair<String, File>> {
        val db = context.getDatabasePath(LifeDatabase.NAME)
        val out = mutableListOf("db/${LifeDatabase.NAME}" to db)
        File(context.filesDir, "datastore").listFiles()?.forEach { out += "datastore/${it.name}" to it }
        File(context.filesDir, "documents").listFiles()?.filter { it.isFile }?.forEach { out += "documents/${it.name}" to it }
        return out.filter { it.second.isFile }
    }

    /** Writes the encrypted backup to [target]. Returns the size in bytes. */
    suspend fun export(context: Context, target: Uri, password: CharArray): Int = withContext(Dispatchers.IO) {
        val c = context.lifeApp.container
        // Fold the write-ahead log into the main file so a single file holds everything.
        c.db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            for ((name, f) in files(context)) { z.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
        val bytes = encrypt(zip.toByteArray(), password)
        context.contentResolver.openOutputStream(target, "wt")?.use { it.write(bytes) } ?: error("לא הצלחתי לכתוב לקובץ")
        bytes.size
    }

    /** Safe entry names only: no "..", no absolute paths, only the three known folders. */
    internal fun safeName(n: String): Boolean =
        !n.contains("..") && !n.startsWith("/") && !n.contains('\\') && (n.startsWith("db/") || n.startsWith("datastore/") || n.startsWith("documents/")) &&
            n.count { it == '/' } == 1 && n.substringAfter('/').isNotBlank()

    /** Replaces all data with the backup, then restarts the app. Throws [WrongPassword] / [NotABackup]. */
    suspend fun restore(context: Context, source: Uri, password: CharArray) = withContext(Dispatchers.IO) {
        val data = context.contentResolver.openInputStream(source)?.use { it.readBytes() } ?: throw NotABackup()
        val zip = decrypt(data, password)
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory && safeName(e.name)) entries[e.name] = z.readBytes()
            }
        }
        if (entries.keys.none { it.startsWith("db/") }) throw NotABackup()
        context.lifeApp.container.db.close()
        val dbFile = context.getDatabasePath(LifeDatabase.NAME)
        listOf("", "-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
        File(context.filesDir, "documents").deleteRecursively()
        for ((name, bytes) in entries) {
            val dir = when (name.substringBefore('/')) { "db" -> dbFile.parentFile!!; "datastore" -> File(context.filesDir, "datastore"); else -> File(context.filesDir, "documents") }
            dir.mkdirs()
            val target = if (name.startsWith("db/")) dbFile else File(dir, name.substringAfter('/'))
            target.writeBytes(bytes)
        }
        restart(context)
    }

    private fun restart(context: Context) {
        val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(i)
        Runtime.getRuntime().exit(0)
    }
}
