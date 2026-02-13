package com.workprofile.launcher

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log

/**
 * Runs inside each profile and executes sandbox commands.
 * Personal profile sends commands to work profile through CrossProfileBridge.
 */
class ProfileControlActivity : Activity() {

    companion object {
        const val TAG = "ProfileControl"

        // Compatibility aliases for existing callers.
        const val ACTION_LOCK_PROFILE = SandboxContract.ACTION_LOCK_PROFILE
        const val EXTRA_COMMAND = SandboxContract.EXTRA_COMMAND
        const val EXTRA_APP_LIST = SandboxContract.EXTRA_APP_LIST
        const val EXTRA_PASS_HASH = SandboxContract.EXTRA_PASS_HASH
        const val EXTRA_SECRET_CODE = SandboxContract.EXTRA_SECRET_CODE
        const val EXTRA_SEC_QUESTION = SandboxContract.EXTRA_SEC_QUESTION
        const val EXTRA_SEC_ANSWER_HASH = SandboxContract.EXTRA_SEC_ANSWER_HASH

        const val CMD_HIDE = SandboxContract.CMD_HIDE
        const val CMD_UNHIDE = SandboxContract.CMD_UNHIDE
        const val CMD_INSTALL = SandboxContract.CMD_INSTALL
        const val CMD_LOCK_PROFILE = SandboxContract.CMD_LOCK_PROFILE
        const val CMD_SYNC_PASSWORD = SandboxContract.CMD_SYNC_PASSWORD
        const val CMD_SYNC_SECRET_CODE = SandboxContract.CMD_SYNC_SECRET_CODE
        const val CMD_SYNC_APPS = SandboxContract.CMD_SYNC_APPS
        const val CMD_SYNC_NOTES = SandboxContract.CMD_SYNC_NOTES
    }

    private data class CommandRequest(
        val command: String,
        val apps: List<String>
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureCrossProfileFilterIfOwner()

        val request = parseRequest(intent)
        if (request == null) {
            Log.w(TAG, "No valid command request")
            finish()
            return
        }

        when (request.command) {
            CMD_HIDE -> runAdminAppCommand(request.apps) { setAppsHidden(it, true) }
            CMD_UNHIDE -> runAdminAppCommand(request.apps) { setAppsHidden(it, false) }
            CMD_INSTALL -> runAdminAppCommand(request.apps) {
                installApps(it)
                setAppsHidden(it, true)
            }
            CMD_LOCK_PROFILE -> lockProfile()
            CMD_SYNC_PASSWORD -> syncPassword(
                intent.getStringExtra(EXTRA_PASS_HASH),
                intent.getStringExtra(EXTRA_SEC_QUESTION),
                intent.getStringExtra(EXTRA_SEC_ANSWER_HASH)
            )
            CMD_SYNC_SECRET_CODE -> syncSecretCode(intent.getStringExtra(EXTRA_SECRET_CODE))
            CMD_SYNC_APPS -> syncAppList(request.apps)
            CMD_SYNC_NOTES -> syncNote(
                intent.getLongExtra(SandboxContract.EXTRA_NOTE_ID, -1L),
                intent.getStringExtra(SandboxContract.EXTRA_NOTE_TITLE).orEmpty(),
                intent.getStringExtra(SandboxContract.EXTRA_NOTE_CONTENT).orEmpty(),
                intent.getBooleanExtra(SandboxContract.EXTRA_NOTE_DELETED, false)
            )
            else -> Log.w(TAG, "Unknown command: ${request.command}")
        }

        finish()
    }

    private fun parseRequest(sourceIntent: Intent?): CommandRequest? {
        if (sourceIntent == null) return null

        if (sourceIntent.action == ACTION_LOCK_PROFILE) {
            return CommandRequest(CMD_LOCK_PROFILE, emptyList())
        }

        if (sourceIntent.action == SandboxContract.ACTION_SANDBOX_COMMAND) {
            val command = sourceIntent.getStringExtra(EXTRA_COMMAND) ?: return null
            val payloadApps = sourceIntent.getStringArrayListExtra(EXTRA_APP_LIST)
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()

            if (payloadApps.isNotEmpty()) {
                cacheAppList(payloadApps)
            }

            val resolvedApps = if (payloadApps.isNotEmpty()) payloadApps else getCachedAppList()
            return CommandRequest(command, resolvedApps)
        }

        // Launcher alias fallback path.
        val alias = sourceIntent.component?.className.orEmpty()
        val command = when {
            alias.endsWith("ProfileControlHide") -> CMD_HIDE
            alias.endsWith("ProfileControlUnhide") -> CMD_UNHIDE
            alias.endsWith("ProfileControlLock") -> CMD_LOCK_PROFILE
            else -> null
        } ?: return null

        return CommandRequest(command, getCachedAppList())
    }

    private fun runAdminAppCommand(apps: List<String>, action: (List<String>) -> Unit) {
        if (apps.isEmpty()) {
            Log.w(TAG, "Command skipped: empty app list")
            return
        }

        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!dpm.isProfileOwnerApp(packageName)) {
            Log.e(TAG, "Command rejected: app is not profile owner in this profile")
            return
        }

        action(apps)
    }

    private fun setAppsHidden(apps: List<String>, hidden: Boolean) {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = MyDeviceAdminReceiver.getComponentName(this)

        var changed = 0
        for (pkg in apps.distinct()) {
            if (MyDeviceAdminReceiver.shouldNeverHide(pkg, packageName)) continue

            runCatching {
                val before = dpm.isApplicationHidden(admin, pkg)
                if (before != hidden) {
                    dpm.setApplicationHidden(admin, pkg, hidden)
                    changed++
                }
            }.onFailure {
                Log.w(TAG, "Failed hidden=$hidden for $pkg: ${it.message}")
            }
        }
        Log.i(TAG, "Applied hidden=$hidden to $changed package(s)")
    }

    private fun installApps(apps: List<String>) {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = MyDeviceAdminReceiver.getComponentName(this)

        var installed = 0
        for (pkg in apps.distinct()) {
            if (MyDeviceAdminReceiver.shouldNeverHide(pkg, packageName)) continue

            runCatching {
                if (dpm.installExistingPackage(admin, pkg)) installed++
            }.onFailure {
                Log.w(TAG, "Install failed for $pkg: ${it.message}")
            }
        }
        Log.i(TAG, "Installed $installed package(s) into managed profile")
    }

    private fun syncPassword(hash: String?, question: String?, answerHash: String?) {
        if (hash.isNullOrBlank() || question.isNullOrBlank() || answerHash.isNullOrBlank()) return

        getSharedPreferences(SandboxContract.PREF_PASSWORD, Context.MODE_PRIVATE)
            .edit()
            .putString(SandboxContract.KEY_PASSWORD_HASH, hash)
            .putString(SandboxContract.KEY_SECURITY_QUESTION, question)
            .putString(SandboxContract.KEY_SECURITY_ANSWER_HASH, answerHash)
            .apply()
    }

    private fun syncSecretCode(code: String?) {
        if (code.isNullOrBlank()) return
        getSharedPreferences(SandboxContract.PREF_WORK, Context.MODE_PRIVATE)
            .edit()
            .putString(SandboxContract.KEY_SECRET_CODE, code)
            .apply()
    }

    private fun syncAppList(apps: List<String>) {
        getSharedPreferences(SandboxContract.PREF_SANDBOX_APPS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(SandboxContract.KEY_SELECTED_APPS, apps.toSet())
            .apply()
        cacheAppList(apps)
        Log.i(TAG, "Synced ${apps.size} sandbox app(s)")
    }

    private fun syncNote(id: Long, title: String, content: String, deleted: Boolean) {
        if (id <= 0L) return
        val db = NotesDbHelper(this)
        runCatching {
            if (deleted) db.deleteNote(id) else db.upsertNote(id, title, content)
        }.onFailure {
            Log.e(TAG, "Note sync failed: ${it.message}")
        }
    }

    private fun cacheAppList(apps: List<String>) {
        getSharedPreferences(SandboxContract.PREF_PROFILE_CACHE, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(SandboxContract.KEY_CACHED_APPS, apps.toSet())
            .apply()
    }

    private fun getCachedAppList(): List<String> {
        return getSharedPreferences(SandboxContract.PREF_PROFILE_CACHE, Context.MODE_PRIVATE)
            .getStringSet(SandboxContract.KEY_CACHED_APPS, emptySet())
            ?.toList()
            .orEmpty()
    }

    private fun ensureCrossProfileFilterIfOwner() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!dpm.isProfileOwnerApp(packageName)) return

        val prefs = getSharedPreferences(SandboxContract.PREF_PROFILE_CACHE, Context.MODE_PRIVATE)
        if (prefs.getBoolean(SandboxContract.KEY_FILTER_SETUP, false)) return

        MyDeviceAdminReceiver.setupCrossProfileFilter(this)
        prefs.edit().putBoolean(SandboxContract.KEY_FILTER_SETUP, true).apply()
    }

    private fun lockProfile() {
        val me = android.os.Process.myUserHandle()
        if (!ProfileUsers.requestQuietMode(this, me, true)) {
            Log.e(TAG, "Failed to lock profile")
        }
    }
}
