package com.workprofile.launcher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    companion object {
        private const val TAG = "MainActivity"
    }

    private lateinit var profileManager: ProfileManager
    private lateinit var dbHelper: NotesDbHelper
    private lateinit var notesAdapter: NotesAdapter
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var tvGreeting: TextView
    private lateinit var tvTime: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnSetup: MaterialButton
    private lateinit var rvNotes: RecyclerView

    private val clockRunnable = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 60_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        profileManager = ProfileManager(this)
        dbHelper = NotesDbHelper(this)

        tvGreeting = findViewById(R.id.tvGreeting)
        tvTime = findViewById(R.id.tvTime)
        tvDate = findViewById(R.id.tvDate)
        tvStatus = findViewById(R.id.tvStatus)
        btnSetup = findViewById(R.id.btnSetup)
        rvNotes = findViewById(R.id.rvNotes)

        findViewById<TextView>(R.id.tvTitle).setOnLongClickListener {
            startActivity(Intent(this, PasswordActivity::class.java))
            true
        }

        btnSetup.setOnClickListener { handleSetupClick() }
        findViewById<MaterialButton>(R.id.btnAddNote).setOnClickListener {
            startActivity(NoteEditorActivity.newIntent(this))
        }

        setupNotes()
        updateClock()
        updateGreeting()
        checkProfileStatus()
    }

    override fun onResume() {
        super.onResume()
        handler.post(clockRunnable)
        updateGreeting()
        loadNotes()
        checkProfileStatus()
        ensureSandboxAppsHidden()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(clockRunnable)
    }

    override fun onStop() {
        super.onStop()
        ensureSandboxAppsHidden()
    }

    private fun setupNotes() {
        rvNotes.layoutManager = LinearLayoutManager(this)
        notesAdapter = NotesAdapter(
            notes = emptyList(),
            onNoteClick = {
                startActivity(NoteEditorActivity.newIntent(this, it.id, it.title, it.content))
            },
            onNoteLongClick = { showDeleteDialog(it) }
        )
        rvNotes.adapter = notesAdapter
    }

    private fun loadNotes() {
        runCatching {
            notesAdapter.updateNotes(dbHelper.getAllNotes())
        }.onFailure {
            Log.e(TAG, "Failed to load notes: ${it.message}")
        }
    }

    private fun showDeleteDialog(note: Note) {
        AlertDialog.Builder(this)
            .setTitle("Delete Note")
            .setMessage("Delete '${note.title}'?")
            .setPositiveButton("Delete") { _, _ ->
                runCatching {
                    dbHelper.deleteNote(note.id)
                    loadNotes()
                    syncNoteToOtherProfile(note.id, "", "", deleted = true)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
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

    private fun selectedSandboxApps(): Set<String> {
        return getSharedPreferences(SandboxContract.PREF_SANDBOX_APPS, MODE_PRIVATE)
            .getStringSet(SandboxContract.KEY_SELECTED_APPS, emptySet())
            .orEmpty()
    }

    private fun ensureSandboxAppsHidden() {
        if (ProfileUsers.isCurrentManagedProfile(this)) return

        val apps = selectedSandboxApps()
        if (apps.isEmpty()) return

        val target = ProfileUsers.commandTarget(this) ?: return
        if (ProfileUsers.isQuietMode(this, target)) return

        CrossProfileBridge.sendToUser(
            context = this,
            targetUser = target,
            command = SandboxContract.CMD_HIDE,
            apps = apps.toList()
        )
    }

    private fun updateClock() {
        val now = Date()
        tvTime.text = SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)
        tvDate.text = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now)
    }

    private fun updateGreeting() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        tvGreeting.text = when {
            hour < 5 -> "Good Night"
            hour < 12 -> "Good Morning"
            hour < 17 -> "Good Afternoon"
            hour < 21 -> "Good Evening"
            else -> "Good Night"
        }
    }

    private fun checkProfileStatus() {
        when {
            profileManager.isProfileOwner() -> {
                btnSetup.visibility = View.GONE
                tvStatus.text = "✓ Secure (Work Side)"
            }

            profileManager.hasWorkProfile() && profileManager.isAppInstalledInWorkProfile() -> {
                btnSetup.visibility = View.GONE
                tvStatus.text = "✓ Ready"
            }

            profileManager.hasWorkProfile() -> {
                btnSetup.visibility = View.VISIBLE
                btnSetup.text = "⚠ Fix Profile"
                btnSetup.setOnClickListener { showRepairDialog() }
                tvStatus.text = "Broken link: app missing in Work Profile"
            }

            else -> {
                btnSetup.visibility = View.VISIBLE
                btnSetup.text = "⚙ Setup"
                btnSetup.setOnClickListener { handleSetupClick() }
                tvStatus.text = ""
            }
        }
    }

    private fun showRepairDialog() {
        AlertDialog.Builder(this)
            .setTitle("Work Profile Link Broken")
            .setMessage(
                "A secondary profile exists but this app is missing inside it.\n\n" +
                    "Fix steps:\n" +
                    "1. Remove the old Work Profile from system settings.\n" +
                    "2. Open this app and run Setup again."
            )
            .setPositiveButton("Open Settings") { _, _ ->
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_SYNC_SETTINGS)) }
                    .onFailure { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handleSetupClick() {
        if (profileManager.supportsPrivateSpace()) {
            AlertDialog.Builder(this)
                .setTitle("Setup")
                .setMessage("Choose setup method")
                .setPositiveButton("System") { _, _ -> profileManager.openPrivateSpaceSettings(this) }
                .setNeutralButton("Custom") { _, _ -> profileManager.provisionWorkProfile(this) }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Create Hidden Space")
            .setMessage("Create a managed work profile?")
            .setPositiveButton("Start") { _, _ -> profileManager.provisionWorkProfile(this) }
            .setNeutralButton("ADB") { _, _ -> profileManager.showAdbDialog(this) }
            .show()
    }

    @Deprecated("Use Activity Result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != ProfileManager.REQUEST_PROVISION_PROFILE) return

        if (resultCode == Activity.RESULT_OK) {
            Toast.makeText(this, "Profile created", Toast.LENGTH_LONG).show()
            handler.postDelayed({ checkProfileStatus() }, 2000L)
        } else {
            Toast.makeText(this, "Setup cancelled", Toast.LENGTH_LONG).show()
            profileManager.showAdbDialog(this)
        }
    }
}
