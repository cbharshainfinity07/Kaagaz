package com.kaagaz.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "saved_documents")
internal data class SavedDocument(
    @PrimaryKey val id: String,
    val title: String,
    val summary: String,
    val ocrText: String,
    val risky: Boolean,
    val savedAt: Long,
)

internal data class SavedDocumentRow(val id: String, val title: String, val savedAt: Long)

@Entity(tableName = "trusted_contact")
internal data class TrustedContact(
    @PrimaryKey val slot: Int = 1,
    val name: String,
    val phone: String,
)

@Dao
internal interface DocumentDao {
    @Query("SELECT id, title, savedAt FROM saved_documents ORDER BY savedAt DESC, id")
    fun observeList(): Flow<List<SavedDocumentRow>>

    @Query("SELECT * FROM saved_documents WHERE id = :id")
    fun observeDocument(id: String): Flow<SavedDocument?>

    @Query("SELECT id FROM saved_documents")
    suspend fun savedIds(): List<String>

    @Query("SELECT EXISTS (SELECT 1 FROM saved_documents WHERE id = :id)")
    suspend fun contains(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(document: SavedDocument)

    @Query("SELECT * FROM trusted_contact WHERE slot = 1")
    fun observeContact(): Flow<TrustedContact?>

    @Upsert
    suspend fun rememberContact(contact: TrustedContact)

    @Query("DELETE FROM trusted_contact WHERE slot = 1")
    suspend fun forgetContact()
}

@Database(entities = [SavedDocument::class, TrustedContact::class], version = 1, exportSchema = true)
internal abstract class DocumentDatabase : RoomDatabase() {
    abstract fun documents(): DocumentDao
}
