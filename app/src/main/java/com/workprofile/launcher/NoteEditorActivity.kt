package com.workprofile.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import android.util.Log
import java.util.Random

/**
 * NoteEditorActivity - Innocent note editor.
 * 
 * SECRET BEHAVIOR: When user taps Save:
 * - If content matches the stored password → opens Sandbox (note is NOT saved)
 * - If no password set yet and content matches a setup trigger → prompts to set password
 * - Otherwise → saves the note normally (completely innocent)
 * 
 * This makes the entry point invisible — it looks like a normal notes app.
 */
class NoteEditorActivity : AppCompatActivity() {

    private lateinit var etTitle: EditText
    private lateinit var etContent: EditText
    private lateinit var dbHelper: NotesDbHelper
    private lateinit var passwordManager: PasswordManager
    private var noteId: Long = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_note_editor)

        dbHelper = NotesDbHelper(this)
        passwordManager = PasswordManager(this)
        etTitle = findViewById(R.id.etTitle)
        etContent = findViewById(R.id.etContent)

        val btnBack: android.widget.ImageButton = findViewById(R.id.btnBack)
        val btnSave: MaterialButton = findViewById(R.id.btnSave)

        btnBack.setOnClickListener { finish() }

        if (intent.hasExtra(EXTRA_NOTE_ID)) {
            noteId = intent.getLongExtra(EXTRA_NOTE_ID, -1)
            val title = intent.getStringExtra(EXTRA_NOTE_TITLE)
            val content = intent.getStringExtra(EXTRA_NOTE_CONTENT)
            etTitle.setText(title)
            etContent.setText(content)
        }

        btnSave.setOnClickListener {
            handleSave()
        }
    }

    private fun handleSave() {
        val title = etTitle.text.toString().trim()
        val content = etContent.text.toString().trim()

        if (title.isEmpty() && content.isEmpty()) {
            Toast.makeText(this, "Note cannot be empty", Toast.LENGTH_SHORT).show()
            return
        }

        // --- SECRET CHECK ---
        if (content.isNotEmpty() && noteId == -1L) {
            // Only check for new notes (not editing existing ones)
            if (!passwordManager.isPasswordSet()) {
                // No password yet — if content looks like a password attempt (4+ chars, no spaces/newlines),
                // prompt to set it up as the secret password
                if (content.length >= 4 && !content.contains("\n") && !content.contains(" ")) {
                    showPasswordSetupDialog(title, content)
                    return
                }
            } else {
                // Password exists — check if content matches
                if (passwordManager.verifyPassword(content)) {
                    // PASSWORD MATCHED! Open sandbox silently
                    openSandbox()
                    return
                }
            }
        }

        // --- NORMAL SAVE (innocent behavior) ---
        saveNoteNormally(title, content)
    }

    private fun showPasswordSetupDialog(title: String, potentialPassword: String) {
        // Ask security question to complete setup
        val securityQuestions = arrayOf(
            "What is your pet's name?",
            "What is your mother's maiden name?",
            "What city were you born in?",
            "What is your favorite movie?",
            "What was the name of your first school?",
            "What is your favorite food?",
            "What is your best friend's name?"
        )

        var selectedQuestion = 0
        val answerInput = EditText(this).apply {
            hint = "Your answer"
            setPadding(48, 32, 48, 32)
        }

        AlertDialog.Builder(this)
            .setTitle("Security Question")
            .setMessage("Choose a security question for recovery:")
            .setSingleChoiceItems(securityQuestions, 0) { _, which ->
                selectedQuestion = which
            }
            .setView(answerInput)
            .setPositiveButton("Save") { _, _ ->
                val answer = answerInput.text.toString().trim()
                if (answer.isEmpty()) {
                    Toast.makeText(this, "Answer required", Toast.LENGTH_SHORT).show()
                    // Just save as normal note since they cancelled
                    saveNoteNormally(title, potentialPassword)
                } else {
                    passwordManager.setPassword(
                        potentialPassword,
                        securityQuestions[selectedQuestion],
                        answer
                    )
                    Toast.makeText(this, "Note saved", Toast.LENGTH_SHORT).show()
                    openSandbox()
                }
            }
            .setNegativeButton("Cancel") { _, _ ->
                // User cancelled — just save note normally
                saveNoteNormally(title, potentialPassword)
            }
            .show()
    }

    private fun saveNoteNormally(title: String, content: String) {
        val finalId: Long
        if (noteId != -1L) {
            dbHelper.updateNote(noteId, title, content)
            finalId = noteId
        } else {
            val colors = arrayOf(
                0xFF6C63FF.toInt(),
                0xFFFF6B6B.toInt(),
                0xFF4ECB71.toInt(),
                0xFFFFA726.toInt(),
                0xFF29B6F6.toInt(),
                0xFFFF7043.toInt()
            )
            val color = colors[Random().nextInt(colors.size)]
            finalId = dbHelper.addNote(title, content, color)
        }
        
        // SYNC: Push the updated/new note to the other profile
        syncNoteToWorkProfile(finalId, title, content)
        
        finish()
    }

    private fun syncNoteToWorkProfile(id: Long, title: String, content: String, deleted: Boolean = false) {
        try {
            val um = getSystemService(Context.USER_SERVICE) as android.os.UserManager
            val self = android.os.Process.myUserHandle()
            val other = um.userProfiles.find { it != self } ?: return
            
            val intent = Intent(MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND).apply {
                setClass(this@NoteEditorActivity, ProfileControlActivity::class.java)
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(ProfileControlActivity.EXTRA_COMMAND, ProfileControlActivity.CMD_SYNC_NOTES)
                putExtra("note_id", id)
                putExtra("note_title", title)
                putExtra("note_content", content)
                putExtra("note_deleted", deleted)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            IntentHelper.startActivityAsUser(this, intent, other)
            Log.i("NoteEditor", "Syncing note $id to $other")
        } catch (e: Exception) { Log.e("NoteEditor", "Sync failed: ${e.message}") }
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

        fun newIntent(context: Context, noteId: Long = -1, title: String = "", content: String = ""): Intent {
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
