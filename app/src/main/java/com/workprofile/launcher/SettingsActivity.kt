package com.workprofile.launcher

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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

class SettingsActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "SettingsActivity"
    }

    private lateinit var profileManager: ProfileManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        excludeFromRecents()

        profileManager = ProfileManager(this)

        val btnBack: ImageButton = findViewById(R.id.btnBack)
        val etCode: TextInputEditText = findViewById(R.id.etSecretCode)
        val btnSaveCode: MaterialButton = findViewById(R.id.btnSaveCode)
        val tvProfileStatus: TextView = findViewById(R.id.tvProfileStatus)
        val tvProfileDetails: TextView = findViewById(R.id.tvProfileDetails)
        val btnDebugInfo: MaterialButton = findViewById(R.id.btnDebugInfo)

        btnBack.setOnClickListener { finish() }

        val prefs = getSharedPreferences(SandboxContract.PREF_WORK, Context.MODE_PRIVATE)
        val savedCode = prefs.getString(SandboxContract.KEY_SECRET_CODE, SandboxContract.DEFAULT_SECRET_CODE)
            ?: SandboxContract.DEFAULT_SECRET_CODE
        etCode.setText(savedCode)

        btnSaveCode.setOnClickListener {
            val newCode = etCode.text?.toString()?.trim().orEmpty()
            if (newCode.length < 3) {
                Toast.makeText(this, "Code must be at least 3 digits", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            prefs.edit().putString(SandboxContract.KEY_SECRET_CODE, newCode).apply()
            syncSecretCodeToOtherProfile(newCode)
            Toast.makeText(this, "Secret code saved", Toast.LENGTH_SHORT).show()
        }

        when {
            profileManager.isProfileOwner() -> {
                tvProfileStatus.text = "Status: Profile Owner active"
                tvProfileDetails.text = "Running inside managed profile with full admin privileges."
            }

            profileManager.hasWorkProfile() && profileManager.isAppInstalledInWorkProfile() -> {
                tvProfileStatus.text = "Status: Work Profile connected"
                tvProfileDetails.text =
                    "Secondary profile found and app is installed. Hidden mode is ${if (profileManager.isProfileHidden()) "ON" else "OFF"}."
            }

            profileManager.hasWorkProfile() -> {
                tvProfileStatus.text = "Status: Work Profile detected (broken link)"
                tvProfileDetails.text = "Secondary profile exists, but this app is missing there."
            }

            profileManager.supportsPrivateSpace() -> {
                tvProfileStatus.text = "Status: Private Space supported"
                tvProfileDetails.text = "Device supports Android Private Space on API ${Build.VERSION.SDK_INT}."
            }

            else -> {
                tvProfileStatus.text = "Status: Sandbox only"
                tvProfileDetails.text = "No work profile detected on this device."
            }
        }

        btnDebugInfo.setOnClickListener {
            val debug = profileManager.getDebugInfo()
            AlertDialog.Builder(this)
                .setTitle("Debug Info")
                .setMessage(debug)
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy") { _, _ ->
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("debug-info", debug))
                    Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
                }
                .show()
        }
    }

    private fun syncSecretCodeToOtherProfile(code: String) {
        val target = ProfileUsers.commandTarget(this) ?: return
        val sent = CrossProfileBridge.sendToUser(
            context = this,
            targetUser = target,
            command = SandboxContract.CMD_SYNC_SECRET_CODE,
            extras = { putExtra(SandboxContract.EXTRA_SECRET_CODE, code) }
        )
        if (!sent) {
            Log.w(TAG, "Secret code sync failed")
        }
    }

    private fun excludeFromRecents() {
        runCatching {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            am.appTasks.forEach { it.setExcludeFromRecents(true) }
        }
    }
}
