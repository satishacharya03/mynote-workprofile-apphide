package com.workprofile.launcher

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.provider.BaseColumns
import kotlin.random.Random

class NotesDbHelper(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    companion object {
        const val DATABASE_NAME = "Notes.db"
        const val DATABASE_VERSION = 2

        object NoteEntry : BaseColumns {
            const val TABLE_NAME = "notes"
            const val COLUMN_TITLE = "title"
            const val COLUMN_CONTENT = "content"
            const val COLUMN_TIMESTAMP = "timestamp"
            const val COLUMN_COLOR = "color"
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        val createTable = "CREATE TABLE ${NoteEntry.TABLE_NAME} (" +
                "${BaseColumns._ID} INTEGER PRIMARY KEY," +
                "${NoteEntry.COLUMN_TITLE} TEXT," +
                "${NoteEntry.COLUMN_CONTENT} TEXT," +
                "${NoteEntry.COLUMN_TIMESTAMP} INTEGER," +
                "${NoteEntry.COLUMN_COLOR} INTEGER)"
        db.execSQL(createTable)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS ${NoteEntry.TABLE_NAME}")
        onCreate(db)
    }

    fun addNote(title: String, content: String, color: Int): Long {
        val db = writableDatabase
        // Generate robust random ID to avoid cross-profile collisions
        val id = System.currentTimeMillis() + Random.nextInt(100000)
        
        val values = ContentValues().apply {
            put(BaseColumns._ID, id)
            put(NoteEntry.COLUMN_TITLE, title)
            put(NoteEntry.COLUMN_CONTENT, content)
            put(NoteEntry.COLUMN_TIMESTAMP, System.currentTimeMillis())
            put(NoteEntry.COLUMN_COLOR, color)
        }
        return db.insert(NoteEntry.TABLE_NAME, null, values)
    }

    fun upsertNote(id: Long, title: String, content: String) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(BaseColumns._ID, id)
            put(NoteEntry.COLUMN_TITLE, title)
            put(NoteEntry.COLUMN_CONTENT, content)
            put(NoteEntry.COLUMN_TIMESTAMP, System.currentTimeMillis())
        }
        db.insertWithOnConflict(NoteEntry.TABLE_NAME, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateNote(id: Long, title: String, content: String): Int {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(NoteEntry.COLUMN_TITLE, title)
            put(NoteEntry.COLUMN_CONTENT, content)
            put(NoteEntry.COLUMN_TIMESTAMP, System.currentTimeMillis())
        }
        return db.update(NoteEntry.TABLE_NAME, values, "${BaseColumns._ID} = ?", arrayOf(id.toString()))
    }

    fun deleteNote(id: Long): Int {
        val db = writableDatabase
        return db.delete(NoteEntry.TABLE_NAME, "${BaseColumns._ID} = ?", arrayOf(id.toString()))
    }

    fun getAllNotes(): List<Note> {
        val notes = mutableListOf<Note>()
        val db = readableDatabase
        val projection = arrayOf(
            BaseColumns._ID,
            NoteEntry.COLUMN_TITLE,
            NoteEntry.COLUMN_CONTENT,
            NoteEntry.COLUMN_TIMESTAMP,
            NoteEntry.COLUMN_COLOR
        )
        val cursor = db.query(
            NoteEntry.TABLE_NAME,
            projection,
            null,
            null,
            null,
            null,
            "${NoteEntry.COLUMN_TIMESTAMP} DESC"
        )

        with(cursor) {
            while (moveToNext()) {
                val id = getLong(getColumnIndexOrThrow(BaseColumns._ID))
                val title = getString(getColumnIndexOrThrow(NoteEntry.COLUMN_TITLE))
                val content = getString(getColumnIndexOrThrow(NoteEntry.COLUMN_CONTENT))
                val timestamp = getLong(getColumnIndexOrThrow(NoteEntry.COLUMN_TIMESTAMP))
                val color = getInt(getColumnIndexOrThrow(NoteEntry.COLUMN_COLOR))
                notes.add(Note(id, title, content, timestamp, color))
            }
        }
        cursor.close()
        return notes
    }
}
