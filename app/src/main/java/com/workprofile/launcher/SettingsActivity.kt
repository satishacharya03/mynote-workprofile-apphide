package com.workprofile.launcher

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

/**
 * Settings - Secret code config + profile info + debug.
 */
class SettingsActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "SettingsActivity"
        private const val PREF_SECRET = "work_profile_prefs" // Fixed to match Receiver
        private const val KEY_CODE = "secret_code"
        private const val DEFAULT_CODE = "12345"
    }

    private lateinit var profileManager: ProfileManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        excludeFromRecents()

        profileManager = ProfileManager(this)

        val btnBack: ImageButton = findViewById(R.id.btnBack)
        val etCode: TextInputEditText = findViewById(R.id.etSecretCode)
        val btnSave: MaterialButton = findViewById(R.id.btnSaveCode)
        val tvProfileStatus: TextView = findViewById(R.id.tvProfileStatus)
        val tvProfileDetails: TextView = findViewById(R.id.tvProfileDetails)
        val btnDebug: MaterialButton = findViewById(R.id.btnDebugInfo)

        btnBack.setOnClickListener { finish() }

        // Load saved code
        val prefs = getSharedPreferences(PREF_SECRET, Context.MODE_PRIVATE)
        val currentCode = prefs.getString(KEY_CODE, DEFAULT_CODE) ?: DEFAULT_CODE
        etCode.setText(currentCode)

        // Save code
        btnSave.setOnClickListener {
            val newCode = etCode.text.toString().trim()
            if (newCode.length < 3) {
                Toast.makeText(this, "Code must be at least 3 digits", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit().putString(KEY_CODE, newCode).apply()
            
            // Sync to other profile so it works there too
            syncSecretCodeToOtherProfile(newCode)
            
            Toast.makeText(this, "Secret code saved & synced: *#*#$newCode#*#*", Toast.LENGTH_LONG).show()
        }

        // Profile status
        val isOwner = profileManager.isProfileOwner()
        val hasProfile = profileManager.hasWorkProfile()
        val hasPrivateSpace = profileManager.supportsPrivateSpace()

        when {
            isOwner -> {
                tvProfileStatus.text = "Status: ✓ Profile Owner (active)"
                tvProfileDetails.text = "This app is running as the profile owner inside the managed profile. All profile management features are available."
            }
            hasProfile -> {
                tvProfileStatus.text = "Status: ✓ Work Profile detected"
                tvProfileDetails.text = "A secondary profile with this app is detected. Profile is currently ${if (profileManager.isProfileHidden()) "hidden" else "visible"}."
            }
            hasPrivateSpace -> {
                tvProfileStatus.text = "Status: Android 15 Private Space available"
                tvProfileDetails.text = "Your device supports Android's built-in Private Space feature. Set it up in Settings → Privacy → Private Space.\n\nThe sandbox (select apps) works independently."
            }
            else -> {
                tvProfileStatus.text = "Status: Sandbox mode (no profile)"
                tvProfileDetails.text = "Android ${Build.VERSION.RELEASE} on ${Build.MANUFACTURER} ${Build.MODEL}\n\nThe sandbox works using app selection. For full isolation, create a Work Profile via ADB."
            }
        }

        // Debug info
        btnDebug.setOnClickListener {
            val debugInfo = profileManager.getDebugInfo()
            Log.i(TAG, debugInfo)

            AlertDialog.Builder(this)
                .setTitle("Debug Info")
                .setMessage(debugInfo)
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy") { _, _ ->
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("debug", debugInfo))
                    Toast.makeText(this, "Copied!", Toast.LENGTH_SHORT).show()
                }
                .show()
        }
    }

    private fun excludeFromRecents() {
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            for (task in am.appTasks) task.setExcludeFromRecents(true)
        } catch (e: Exception) { }
    }

    private fun syncSecretCodeToOtherProfile(code: String) {
        try {
            val um = getSystemService(Context.USER_SERVICE) as android.os.UserManager
            val self = android.os.Process.myUserHandle()
            // Target the other profile (Personal <-> Work)
            // Target the other profile (Personal <-> Work)
            val other = um.userProfiles.find { it != self }

            if (other == null) return

            val intent = Intent(MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND).apply {
                setClass(this@SettingsActivity, ProfileControlActivity::class.java)
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(ProfileControlActivity.EXTRA_COMMAND, ProfileControlActivity.CMD_SYNC_SECRET_CODE)
                putExtra(ProfileControlActivity.EXTRA_SECRET_CODE, code)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            IntentHelper.startActivityAsUser(this, intent, other)
            Log.i(TAG, "Secret code synced to $other")
        } catch (e: Exception) { Log.e(TAG, "Failed to sync secret code: ${e.message}") }
    }
}
