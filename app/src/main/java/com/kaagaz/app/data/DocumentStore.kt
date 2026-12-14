package com.kaagaz.app.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private val scanName = Regex("""kaagaz-scan-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\.jpg""")

internal class DocumentStore(context: Context) {
    private val app = context.applicationContext
    private val photoDirectory = File(app.noBackupFilesDir, "document-photos")
    private val writeLock = Mutex()
    private val dao by lazy {
        Room.databaseBuilder(app, DocumentDatabase::class.java, File(app.noBackupFilesDir, "kaagaz.db").absolutePath)
            .build()
            .documents()
    }

    fun observeList() = dao.observeList()

    fun observeContact() = dao.observeContact()

    fun observeDocument(id: String) = dao.observeDocument(id)

    fun savedPhoto(id: String): File? = id.takeIf(scanName::matches)?.let { File(photoDirectory, it) }

    suspend fun rememberContact(contact: TrustedContact) = dao.rememberContact(contact)

    suspend fun forgetContact() = dao.forgetContact()

    suspend fun saveConfirmed(document: SavedDocument) = withContext(Dispatchers.IO + NonCancellable) {
        writeLock.withLock {
            val target = checkNotNull(savedPhoto(document.id))
            val alreadySaved = dao.contains(document.id)
            if (alreadySaved && target.isFile && target.length() > 0) return@withLock

            check(photoDirectory.isDirectory || photoDirectory.mkdirs())
            val source = File(app.cacheDir, document.id)
            val staged = File(photoDirectory, document.id + ".incoming")
            try {
                source.inputStream().use { input ->
                    staged.outputStream().use { output ->
                        check(input.copyTo(output) > 0)
                        output.fd.sync()
                    }
                }
                Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                if (!alreadySaved) dao.insert(document)
            } catch (cause: Exception) {
                if (!alreadySaved) target.delete()
                throw cause
            } finally {
                staged.delete()
            }
        }
    }

    suspend fun cleanInterruptedSaves() = withContext(Dispatchers.IO) {
        writeLock.withLock {
            val files = photoDirectory.listFiles() ?: return@withLock
            val saved = dao.savedIds().toSet()
            for (file in files) {
                val photoName = file.name.removeSuffix(".incoming")
                if (scanName.matches(photoName) && (file.name != photoName || photoName !in saved)) file.delete()
            }
        }
    }
}
