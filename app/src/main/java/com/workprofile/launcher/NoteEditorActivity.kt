package com.workprofile.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import kotlin.random.Random

class NoteEditorActivity : AppCompatActivity() {

    private lateinit var etTitle: EditText
    private lateinit var etContent: EditText
    private lateinit var dbHelper: NotesDbHelper
    private lateinit var passwordManager: PasswordManager
    private var noteId: Long = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_note_editor)

        dbHelper = NotesDbHelper(this)
        passwordManager = PasswordManager(this)
        etTitle = findViewById(R.id.etTitle)
        etContent = findViewById(R.id.etContent)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btnSave).setOnClickListener { handleSave() }

        if (intent.hasExtra(EXTRA_NOTE_ID)) {
            noteId = intent.getLongExtra(EXTRA_NOTE_ID, -1L)
            etTitle.setText(intent.getStringExtra(EXTRA_NOTE_TITLE))
            etContent.setText(intent.getStringExtra(EXTRA_NOTE_CONTENT))
        }
    }

    private fun handleSave() {
        val title = etTitle.text.toString().trim()
        val content = etContent.text.toString().trim()

        if (title.isEmpty() && content.isEmpty()) {
            Toast.makeText(this, "Note cannot be empty", Toast.LENGTH_SHORT).show()
            return
        }

        if (content.isNotEmpty() && noteId == -1L) {
            if (!passwordManager.isPasswordSet()) {
                if (content.length >= 4 && !content.contains("\n") && !content.contains(" ")) {
                    showPasswordSetupDialog(title, content)
                    return
                }
            } else if (passwordManager.verifyPassword(content)) {
                openSandbox()
                return
            }
        }

        saveNoteNormally(title, content)
    }

    private fun showPasswordSetupDialog(title: String, potentialPassword: String) {
        val questions = arrayOf(
            "What is your pet's name?",
            "What is your mother's maiden name?",
            "What city were you born in?",
            "What is your favorite movie?",
            "What was the name of your first school?",
            "What is your favorite food?",
            "What is your best friend's name?"
        )

        var selectedQuestion = 0
        val answerInput = EditText(this).apply { hint = "Your answer" }

        AlertDialog.Builder(this)
            .setTitle("Security Question")
            .setMessage("Choose a recovery question:")
            .setSingleChoiceItems(questions, 0) { _, which -> selectedQuestion = which }
            .setView(answerInput)
            .setPositiveButton("Save") { _, _ ->
                val answer = answerInput.text.toString().trim()
                if (answer.isEmpty()) {
                    saveNoteNormally(title, potentialPassword)
                    return@setPositiveButton
                }

                passwordManager.setPassword(potentialPassword, questions[selectedQuestion], answer)
                openSandbox()
            }
            .setNegativeButton("Cancel") { _, _ ->
                saveNoteNormally(title, potentialPassword)
            }
            .show()
    }

    private fun saveNoteNormally(title: String, content: String) {
        val finalId = if (noteId != -1L) {
            dbHelper.updateNote(noteId, title, content)
            noteId
        } else {
            val colors = arrayOf(
                0xFF6C63FF.toInt(),
                0xFFFF6B6B.toInt(),
                0xFF4ECB71.toInt(),
                0xFFFFA726.toInt(),
                0xFF29B6F6.toInt(),
                0xFFFF7043.toInt()
            )
            dbHelper.addNote(title, content, colors[Random.nextInt(colors.size)])
        }

        syncNoteToOtherProfile(finalId, title, content, deleted = false)
        finish()
    }

    private fun syncNoteToOtherProfile(id: Long, title: String, content: String, deleted: Boolean) {
        val target = ProfileUsers.commandTarget(this) ?: return
        CrossProfileBridge.sendToUser(
            context = this,
            targetUser = target,
            command = SandboxContract.CMD_SYNC_NOTES,
            extras = {
                putExtra(SandboxContract.EXTRA_NOTE_ID, id)
                putExtra(SandboxContract.EXTRA_NOTE_TITLE, title)
                putExtra(SandboxContract.EXTRA_NOTE_CONTENT, content)
                putExtra(SandboxContract.EXTRA_NOTE_DELETED, deleted)
            }
        )
    }

    private fun openSandbox() {
        startActivity(Intent(this, SandboxActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_HISTORY
            )
        })
        finish()
    }

    companion object {
        const val EXTRA_NOTE_ID = "extra_note_id"
        const val EXTRA_NOTE_TITLE = "extra_note_title"
        const val EXTRA_NOTE_CONTENT = "extra_note_content"

        fun newIntent(
            context: Context,
            noteId: Long = -1L,
            title: String = "",
            content: String = ""
        ): Intent {
            return Intent(context, NoteEditorActivity::class.java).apply {
                if (noteId != -1L) {
                    putExtra(EXTRA_NOTE_ID, noteId)
                    putExtra(EXTRA_NOTE_TITLE, title)
                    putExtra(EXTRA_NOTE_CONTENT, content)
                }
            }
        }
    }
}
