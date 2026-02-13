package com.workprofile.launcher

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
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
import java.util.*

class MainActivity : AppCompatActivity() {
    companion object { private const val TAG = "MainActivity" }

    private lateinit var profileManager: ProfileManager
    private lateinit var dbHelper: NotesDbHelper
    private lateinit var notesAdapter: NotesAdapter
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var tvTime: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvGreeting: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnSetup: MaterialButton
    private lateinit var rvNotes: RecyclerView

    private val clockRunnable = object : Runnable {
        override fun run() { updateClock(); handler.postDelayed(this, 60_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // REMOVED excludeFromRecents() to keep it visible in recents (innocent look)
        profileManager = ProfileManager(this)
        dbHelper = NotesDbHelper(this)
        tvTime = findViewById(R.id.tvTime)
        tvDate = findViewById(R.id.tvDate)
        tvGreeting = findViewById(R.id.tvGreeting)
        tvStatus = findViewById(R.id.tvStatus)
        btnSetup = findViewById(R.id.btnSetup)
        rvNotes = findViewById(R.id.rvNotes)

        updateClock(); updateGreeting(); setupNotes()
        btnSetup.setOnClickListener { handleSetupClick() }
        findViewById<MaterialButton>(R.id.btnAddNote).setOnClickListener {
            startActivity(NoteEditorActivity.newIntent(this))
        }
        checkProfileStatus()
    }

    override fun onResume() {
        super.onResume()
        handler.post(clockRunnable); updateGreeting(); checkProfileStatus()
        loadNotes()
        // Ensure sandbox apps stay hidden when on main screen
        ensureSandboxAppsHidden()
    }

    override fun onPause() { super.onPause(); handler.removeCallbacks(clockRunnable) }
    override fun onStop() { super.onStop(); ensureSandboxAppsHidden() }

    /** Send selective hide command for sandbox apps only */
    private fun ensureSandboxAppsHidden() {
        val sandboxApps = getSharedPreferences("sandbox_apps", MODE_PRIVATE)
            .getStringSet("selected_apps", emptySet()) ?: emptySet()
        if (sandboxApps.isEmpty()) return

        try {
            val um = getSystemService(USER_SERVICE) as UserManager
            // Only run this from Personal profile (Parent) targeting Work Profile
            if (um.isManagedProfile) return 

            val wp = um.userProfiles.firstOrNull { it != Process.myUserHandle() } ?: return
            val quiet = try { um.isQuietModeEnabled(wp) } catch (_: Exception) { true }
            if (quiet) return // Profile sleeping = apps already inaccessible

            // Try cross-profile intent with app list
            try {
                val intent = Intent(MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND).apply {
                    setClass(this@MainActivity, ProfileControlActivity::class.java)
                    addCategory(Intent.CATEGORY_DEFAULT)
                    putExtra(ProfileControlActivity.EXTRA_COMMAND, ProfileControlActivity.CMD_HIDE)
                    putStringArrayListExtra(ProfileControlActivity.EXTRA_APP_LIST, ArrayList(sandboxApps.toList()))
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                }
                IntentHelper.startActivityAsUser(this, intent, wp)
                return
            } catch (_: Exception) {}

            // Fallback: alias
            try {
                val la = getSystemService(LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps
                la.startMainActivity(android.content.ComponentName(this, "$packageName.ProfileControlHide"), wp, null, null)
            } catch (_: Exception) {}
        } catch (e: Exception) { Log.e(TAG, "ensureHidden: ${e.message}") }
    }

    private fun setupNotes() {
        try {
            rvNotes.layoutManager = LinearLayoutManager(this)
            notesAdapter = NotesAdapter(emptyList(),
                onNoteClick = { startActivity(NoteEditorActivity.newIntent(this, it.id, it.title, it.content)) },
                onNoteLongClick = { showDeleteDialog(it) })
            rvNotes.adapter = notesAdapter
        } catch (e: Exception) { Log.e(TAG, "setupNotes: ${e.message}") }
    }

    private fun loadNotes() { try { notesAdapter.updateNotes(dbHelper.getAllNotes()) } catch (e: Exception) { Log.e(TAG, "loadNotes: ${e.message}") } }

    private fun showDeleteDialog(note: Note) {
        AlertDialog.Builder(this).setTitle("Delete Note").setMessage("Delete '${note.title}'?")
            .setPositiveButton("Delete") { _, _ -> 
                try { 
                    dbHelper.deleteNote(note.id)
                    loadNotes()
                    // SYNC: Tell the other profile to delete this note too
                    syncNoteToOtherProfile(note.id, "", "", true)
                } catch (_: Exception) {} 
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun syncNoteToOtherProfile(id: Long, title: String, content: String, deleted: Boolean = false) {
        try {
            val um = getSystemService(USER_SERVICE) as UserManager
            val myUser = Process.myUserHandle()
            
            // Determine target: If we are Work Profile, target Parent. If Personal, target Work.
            // Determine target: If we are Work Profile, target Parent. If Personal, target Work.
            // Simplified: Just find the other profile in the list
            val targetUser = um.userProfiles.firstOrNull { it != Process.myUserHandle() }

            if (targetUser == null) {
                Log.w(TAG, "No target profile found for sync")
                return
            }
            
            val intent = Intent(MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND).apply {
                setClass(this@MainActivity, ProfileControlActivity::class.java)
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(ProfileControlActivity.EXTRA_COMMAND, ProfileControlActivity.CMD_SYNC_NOTES)
                putExtra("note_id", id)
                putExtra("note_title", title)
                putExtra("note_content", content)
                putExtra("note_deleted", deleted)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            // Send to specific user
            IntentHelper.startActivityAsUser(this, intent, targetUser)
            Log.d(TAG, "Sent sync note $id to user $targetUser")
        } catch (e: Exception) { Log.e(TAG, "Sync failed: ${e.message}") }
    }

    private fun updateClock() { val n = Date(); tvTime.text = SimpleDateFormat("h:mm a", Locale.getDefault()).format(n); tvDate.text = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(n) }
    private fun updateGreeting() { val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); tvGreeting.text = when { h<5->"Good Night"; h<12->"Good Morning"; h<17->"Good Afternoon"; h<21->"Good Evening"; else->"Good Night" } }

    private fun checkProfileStatus() {
        when {
            profileManager.isProfileOwner() -> { 
                btnSetup.visibility = View.GONE; 
                tvStatus.text = "✓ Secure (Work Side)"; 
                tvStatus.visibility = View.VISIBLE 
            }
            profileManager.hasWorkProfile() -> { 
                if (profileManager.isAppInstalledInWorkProfile()) {
                    btnSetup.visibility = View.GONE; 
                    tvStatus.text = "✓ Ready"; 
                    tvStatus.visibility = View.VISIBLE 
                } else {
                    // Profile exists but app is missing inside it -> BROKEN
                    btnSetup.visibility = View.VISIBLE
                    btnSetup.text = "⚠️ Fix Profile"
                    tvStatus.text = "Broken Link"
                    tvStatus.visibility = View.VISIBLE
                    
                    // Override click listener to show repair instructions
                    btnSetup.setOnClickListener { showRepairDialog() }
                }
            }
            else -> { 
                btnSetup.visibility = View.VISIBLE; 
                btnSetup.text = "⚙️ Setup"; 
                tvStatus.text = ""; 
                tvStatus.visibility = View.VISIBLE
                // Reset listener to standard setup
                btnSetup.setOnClickListener { handleSetupClick() }
            }
        }
    }

    private fun showRepairDialog() {
        AlertDialog.Builder(this)
            .setTitle("Work Profile Broken")
            .setMessage("The Work Profile exists, but this app is not installed inside it. This breaks the connection.\n\n" +
                    "To fix this, you must DELETE the old Work Profile manually:\n\n" +
                    "1. Go to Settings -> Accounts -> Work Profile\n" +
                    "2. Tap 'Remove Work Profile'\n" +
                    "3. Open this app again and click Setup.")
            .setPositiveButton("Open Settings") { _, _ ->
                try { startActivity(Intent(android.provider.Settings.ACTION_SYNC_SETTINGS)) }
                catch (_: Exception) { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handleSetupClick() {
        if (profileManager.supportsPrivateSpace()) {
            AlertDialog.Builder(this).setTitle("Setup").setMessage("Choose method:")
                .setPositiveButton("System") { _, _ -> profileManager.openPrivateSpaceSettings(this) }
                .setNeutralButton("Custom") { _, _ -> profileManager.provisionWorkProfile(this) }
                .setNegativeButton("Cancel", null).show()
        } else {
            AlertDialog.Builder(this).setTitle("Create Hidden Space").setMessage("Create a hidden Work Profile?")
                .setPositiveButton("Start") { _, _ -> profileManager.provisionWorkProfile(this) }
                .setNeutralButton("ADB") { _, _ -> profileManager.showAdbDialog(this) }.show()
        }
    }

    @Deprecated("Use Activity Result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == ProfileManager.REQUEST_PROVISION_PROFILE) {
            if (resultCode == Activity.RESULT_OK) { Toast.makeText(this, "Created!", Toast.LENGTH_LONG).show(); handler.postDelayed({ checkProfileStatus() }, 2000) }
            else { Toast.makeText(this, "Setup cancelled", Toast.LENGTH_LONG).show(); profileManager.showAdbDialog(this) }
        }
    }
}
