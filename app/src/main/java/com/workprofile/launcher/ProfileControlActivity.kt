package com.workprofile.launcher

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log

/**
 * ProfileControlActivity - Runs INSIDE the Work Profile.
 *
 * Receives commands via:
 * 1. Cross-profile intent (ACTION_SANDBOX_COMMAND) with extras — preferred, carries app list
 * 2. Activity-alias (ProfileControlHide/Unhide) — fallback without extras
 *
 * Only hides/unhides the SPECIFIC apps passed in the intent extras.
 * Play Store, Play Services, and system apps are NEVER touched.
 */
class ProfileControlActivity : Activity() {

    companion object {
        const val TAG = "ProfileControl"
        const val ACTION_LOCK_PROFILE = "com.workprofile.launcher.LOCK_PROFILE"
        const val EXTRA_COMMAND = "command"          // "hide" or "unhide"
        const val EXTRA_APP_LIST = "app_list"        // ArrayList<String> of package names
        const val CMD_HIDE = "hide"
        const val CMD_UNHIDE = "unhide"
        // New stealth commands
        const val CMD_HIDE_ICON = "hide_icon"
        const val CMD_UNHIDE_ICON = "unhide_icon"
        
        const val CMD_INSTALL = "install"
        const val CMD_SYNC_PASSWORD = "sync_password"
        const val CMD_SYNC_SECRET_CODE = "sync_secret_code"
        const val CMD_SYNC_APPS = "sync_apps"
        const val CMD_SYNC_NOTES = "sync_notes"

        // Extras for password sync
        const val EXTRA_PASS_HASH = "pass_hash"
        const val EXTRA_SECRET_CODE = "secret_code"
        const val EXTRA_SEC_QUESTION = "sec_question"
        const val EXTRA_SEC_ANSWER_HASH = "sec_answer_hash"

        // SharedPrefs key to cache the app list in the work profile
        private const val PREF_NAME = "profile_control_cache"
        private const val KEY_CACHED_APPS = "cached_sandbox_apps"
        private const val KEY_FILTER_SETUP = "cross_profile_filter_done"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure cross-profile filter is set up
        ensureCrossProfileFilter()

        // Determine command and app list
        val command: String?
        val appList: List<String>?

        if (intent?.action == ACTION_LOCK_PROFILE) {
            lockProfile()
            finish()
            return
        }

        if (intent?.action == MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND) {
            // Cross-profile intent with extras — preferred path
            command = intent.getStringExtra(EXTRA_COMMAND)
            appList = intent.getStringArrayListExtra(EXTRA_APP_LIST)
            Log.i(TAG, "Cross-profile command: $command, apps: ${appList?.size ?: 0}")

            // Cache the list for future alias-based fallback calls
            if (appList != null && appList.isNotEmpty()) {
                cacheAppList(appList)
            }

            // Handle Secret Code Sync
            if (command == CMD_SYNC_SECRET_CODE) {
                val code = intent.getStringExtra(EXTRA_SECRET_CODE)
                if (code != null) {
                    getSharedPreferences("work_profile_prefs", Context.MODE_PRIVATE)
                        .edit().putString("secret_code", code).apply()
                    Log.i(TAG, "Secret code synced: $code")
                }
                finish()
                return
            }
            
            // Handle Password Sync
            if (command == CMD_SYNC_PASSWORD) {
                syncPassword(
                    intent.getStringExtra(EXTRA_PASS_HASH),
                    intent.getStringExtra(EXTRA_SEC_QUESTION),
                    intent.getStringExtra(EXTRA_SEC_ANSWER_HASH)
                )
                finish()
                return
            }

            // Handle App List Sync
            if (command == CMD_SYNC_APPS) {
                if (appList != null) {
                    val sandboxPrefs = getSharedPreferences("sandbox_apps", Context.MODE_PRIVATE)
                    sandboxPrefs.edit().putStringSet("selected_apps", appList.toSet()).apply()
                    Log.i(TAG, "Sandbox app list synced to Work Profile")
                }
                finish()
                return
            }
            
            // Handle Notes Sync
            if (command == CMD_SYNC_NOTES) {
                val syncedNoteId = intent.getLongExtra("note_id", -1)
                val title = intent.getStringExtra("note_title") ?: ""
                val content = intent.getStringExtra("note_content") ?: ""
                val deleted = intent.getBooleanExtra("note_deleted", false)
                syncNote(syncedNoteId, title, content, deleted)
                finish()
                return
            }
        } else {
            // Activity-alias fallback — no extras, read from cache
            val alias = intent.component?.className ?: ""
            command = when {
                alias.endsWith("ProfileControlHide") -> CMD_HIDE
                alias.endsWith("ProfileControlUnhide") -> CMD_UNHIDE
                else -> null
            }
            appList = getCachedAppList()
            Log.i(TAG, "Alias command: $command, cached apps: ${appList?.size ?: 0}")
        }

        // Execute
        if (command != null) {
            // Sync commands can run anywhere (Personal or Work)
            if (command.startsWith("sync_")) {
                 Log.d(TAG, "Sync command handled: $command")
            } 
            // Admin commands require Profile Owner status
            else if (appList != null && appList.isNotEmpty()) {
                 val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                 if (dpm.isProfileOwnerApp(packageName)) {
                    when (command) {
                        CMD_HIDE -> setAppsHidden(appList, true)
                        CMD_UNHIDE -> setAppsHidden(appList, false)
                        CMD_HIDE_ICON -> setAppIconsHidden(appList, true)
                        CMD_UNHIDE_ICON -> setAppIconsHidden(appList, false)
                        CMD_INSTALL -> {
                            installApps(appList)
                            setAppsHidden(appList, true) // Hide immediately after install
                        }
                    }
                 } else {
                     Log.e(TAG, "Ignored $command: Not Profile Owner")
                 }
            }
        } else {
            Log.w(TAG, "No command or empty app list — doing nothing (safe)")
        }

        finish()
    }

    /**
     * Hide or unhide ONLY the specified apps.
     * System-critical apps (Play Store, Play Services etc.) are NEVER touched.
     */
    private fun setAppsHidden(apps: List<String>, hidden: Boolean) {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = MyDeviceAdminReceiver.getComponentName(this)
        val pm = packageManager
        
        if (!dpm.isProfileOwnerApp(packageName)) {
            Log.e(TAG, "Not Profile Owner — cannot modify app visibility")
            return
        }

        // Stealth: Hide our own launcher icon in the Work Profile
        try {
            val launcherComponent = android.content.ComponentName(this, MainActivity::class.java)
            pm.setComponentEnabledSetting(
                launcherComponent,
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                android.content.pm.PackageManager.DONT_KILL_APP
            )
        } catch (e: Exception) {}

        var changed = 0
        for (pkg in apps) {
            if (MyDeviceAdminReceiver.shouldNeverHide(pkg, packageName)) continue
            try {
                val currentlyHidden = dpm.isApplicationHidden(admin, pkg)
                if (currentlyHidden != hidden) {
                    dpm.setApplicationHidden(admin, pkg, hidden)
                    changed++
                }
            } catch (e: Exception) { Log.w(TAG, "Failed for $pkg: ${e.message}") }
        }
        Log.i(TAG, "Set hidden=$hidden for $changed apps")
    }

    /**
     * Stealth Mode: Hide/Show ONLY the app icon (Launcher Activity).
     * The app package remains ENABLED so it can run.
     */
    private fun setAppIconsHidden(apps: List<String>, hidden: Boolean) {
        val pm = packageManager
        var changed = 0
        
        val state = if (hidden) 
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED 
        else 
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        for (pkg in apps) {
            if (MyDeviceAdminReceiver.shouldNeverHide(pkg, packageName)) continue
            
            try {
                // Find the main launcher activity for this package
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
                val resolveInfo = pm.queryIntentActivities(intent, 0).firstOrNull()
                
                if (resolveInfo != null && resolveInfo.activityInfo != null) {
                    val componentName = android.content.ComponentName(pkg, resolveInfo.activityInfo.name)
                    pm.setComponentEnabledSetting(componentName, state, android.content.pm.PackageManager.DONT_KILL_APP)
                    changed++
                    Log.d(TAG, "Icon hidden=$hidden for $pkg")
                } else {
                    Log.w(TAG, "No launcher activity found for $pkg")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to toggle icon for $pkg: ${e.message}")
            }
        }
        Log.i(TAG, "Stealth mode (icon hidden=$hidden) applied to $changed apps")
    }


    /** Clone apps from the personal profile to the work profile */
    private fun installApps(apps: List<String>) {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = MyDeviceAdminReceiver.getComponentName(this)
        
        var installed = 0
        for (pkg in apps) {
            try {
                if (dpm.installExistingPackage(admin, pkg)) {
                    installed++
                    Log.d(TAG, "Installed existing: $pkg")
                }
            } catch (e: Exception) { Log.w(TAG, "Install failed for $pkg: ${e.message}") }
        }
        Log.i(TAG, "Cloning complete: $installed installed")
    }

    /** Sync password settings from personal profile */
    private fun syncPassword(hash: String?, question: String?, answerHash: String?) {
        if (hash == null || question == null || answerHash == null) return
        
        getSharedPreferences("sandbox_password_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("password_hash", hash)
            .putString("security_question", question)
            .putString("security_answer_hash", answerHash)
            .apply()
        Log.i(TAG, "Password settings synced to Work Profile")
    }

    /** Sync individual note data */
    private fun syncNote(id: Long, title: String, content: String, deleted: Boolean) {
        val db = NotesDbHelper(this)
        try {
            if (deleted) {
                db.deleteNote(id)
                Log.d(TAG, "Note deleted in sync: $id")
            } else {
                db.upsertNote(id, title, content)
                Log.d(TAG, "Note upserted in sync: $id")
            }
        } catch (e: Exception) { Log.e(TAG, "Note sync failed: ${e.message}") }
    }

    /** Save app list to work profile's SharedPreferences for alias-based fallback */
    private fun cacheAppList(apps: List<String>) {
        getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_CACHED_APPS, apps.toSet())
            .apply()
    }

    /** Read cached app list from work profile's SharedPreferences */
    private fun getCachedAppList(): List<String>? {
        val cached = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_CACHED_APPS, null)
        return cached?.toList()
    }

    /** Ensure cross-profile intent filter is set up (idempotent) */
    private fun ensureCrossProfileFilter() {
        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_FILTER_SETUP, false)) {
            MyDeviceAdminReceiver.setupCrossProfileFilter(this)
            prefs.edit().putBoolean(KEY_FILTER_SETUP, true).apply()
            Log.i(TAG, "Cross-profile filter initialized on first run")
        }
    }

    /** Put this profile into Quiet Mode (Lock) */
    private fun lockProfile() {
        val um = getSystemService(Context.USER_SERVICE) as android.os.UserManager
        try {
            val myHandle = android.os.Process.myUserHandle()
            // Requesting quiet mode on self (requires being profile owner)
            um.requestQuietModeEnabled(true, myHandle)
            Log.i(TAG, "Quiet mode enabled for work profile")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enabled quiet mode: ${e.message}")
        }
    }
}
