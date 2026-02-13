package com.workprofile.launcher

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/**
 * ProfileManager — Detects and manages Private Space / Work Profile.
 *
 * Strategy:
 * 1. On Android 15+: Detect and use system Private Space
 * 2. On older Android: Provisions standard Work Profile (hidden via Quiet Mode)
 * 3. Fallback: ADB setup if standard provisioning fails (OTP/IT admin issue)
 */
class ProfileManager(private val context: Context) {

    companion object {
        private const val TAG = "ProfileManager"
        const val REQUEST_PROVISION_PROFILE = 1001
        const val PREF_NAME = "work_profile_prefs"
    }

    private val dpm: DevicePolicyManager =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

    private val userManager: UserManager =
        context.getSystemService(Context.USER_SERVICE) as UserManager

    private val launcherApps: LauncherApps =
        context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps

    private val adminComponent: ComponentName =
        MyDeviceAdminReceiver.getComponentName(context)

    // ==================== Android 15 Private Space ====================

    fun supportsPrivateSpace(): Boolean = Build.VERSION.SDK_INT >= 35

    fun hasAnySecondaryProfile(): Boolean {
        val myHandle = Process.myUserHandle()
        return userManager.userProfiles.any { it != myHandle }
    }

    fun openPrivateSpaceSettings(activity: Activity) {
        try {
            val intent = Intent("android.settings.PRIVATE_SPACE_SETTINGS")
            if (intent.resolveActivity(context.packageManager) != null) {
                activity.startActivity(intent)
                return
            }
        } catch (e: Exception) {}

        try { activity.startActivity(Intent(Settings.ACTION_PRIVACY_SETTINGS)) }
        catch (e: Exception) {
            try { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (e2: Exception) {}
        }
    }

    // ==================== Profile Owner Check ====================

    fun isProfileOwner(): Boolean = dpm.isProfileOwnerApp(context.packageName)

    fun isAdminActive(): Boolean = dpm.isAdminActive(adminComponent)

    // ==================== Work Profile Detection ====================

    fun getSecondaryProfileHandle(): UserHandle? {
        val myHandle = Process.myUserHandle()
        for (profile in userManager.userProfiles) {
            if (profile == myHandle) continue
            try {
                val apps = launcherApps.getActivityList(context.packageName, profile)
                if (apps != null && apps.isNotEmpty()) return profile
            } catch (e: Exception) {}
        }
        return null
    }

    fun hasWorkProfile(): Boolean = getSecondaryProfileHandle() != null

    fun isAppInstalledInWorkProfile(): Boolean {
        val profile = getSecondaryProfileHandle() ?: return false
        return try {
            launcherApps.getActivityList(context.packageName, profile).isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun isManagedProfileSupported(): Boolean =
        context.packageManager.hasSystemFeature("android.software.managed_users")

    // ==================== Visibility Control ====================

    fun hideProfile() {
        try {
            val handle = if (isProfileOwner()) Process.myUserHandle() else getSecondaryProfileHandle()
            if (handle != null) {
                // We cannot toggle Quiet Mode from the Personal Profile without privileged permissions.
                // Strategy: Launch a helper activity INSIDE the profile that requests to lock itself.
                
                // Note: Launching an activity into a quiet profile will wake it up first? 
                // No, we want to put it to SLEEP.
                
                // Issue: If it's already awake, we can launch the activity.
                // If it's asleep, we don't need to do anything.
                
                if (!userManager.isQuietModeEnabled(handle)) {
                    val intent = Intent(ProfileControlActivity.ACTION_LOCK_PROFILE).apply {
                        setClass(context, ProfileControlActivity::class.java)
                        action = ProfileControlActivity.ACTION_LOCK_PROFILE
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    }

                    IntentHelper.startActivityAsUser(context, intent, handle)
                    Log.i(TAG, "Sent LOCK signal to profile: $handle")
                }
            }
        } catch (e: Exception) { Log.e(TAG, "Hide failed: ${e.message}") }
    }

    fun showProfile() {
        try {
            val handle = if (isProfileOwner()) Process.myUserHandle() else getSecondaryProfileHandle()
            if (handle != null && userManager.isQuietModeEnabled(handle)) {
                userManager.requestQuietModeEnabled(false, handle)
                Log.i(TAG, "Profile SHOWN (Quiet Mode OFF)")
            }
        } catch (e: Exception) { Log.e(TAG, "Show failed: ${e.message}") }
    }

    fun isProfileHidden(): Boolean {
        try {
            val handle = if (isProfileOwner()) Process.myUserHandle() else getSecondaryProfileHandle()
            if (handle != null) return userManager.isQuietModeEnabled(handle)
        } catch (e: Exception) {}
        return false
    }

    fun enableProfile() {
        if (isProfileOwner()) {
            try { dpm.setProfileEnabled(adminComponent) } catch (e: Exception) {}
        }
    }

    // ==================== Provisioning (Older Android) ====================

    fun provisionWorkProfile(activity: Activity) {
        // Standard intent to create a Work Profile
        val intent = Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, adminComponent)
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true)
            // Ensure we start fresh
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED, false)
        }

        if (intent.resolveActivity(context.packageManager) != null) {
            activity.startActivityForResult(intent, REQUEST_PROVISION_PROFILE)
            Log.i(TAG, "Started standard provisioning")
        } else {
            Log.e(TAG, "Provisioning intent missing")
            Toast.makeText(context, "Cannot start setup automatically", Toast.LENGTH_SHORT).show()
            showAdbDialog(activity)
        }
    }

    fun showAdbDialog(activity: Activity) {
        val userHandleStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) "10" else "10" // Just a placeholder, user needs to check output
        
        val cmd = "adb shell pm create-user --profileOf 0 --managed \"Private Space\"\n" +
                  "adb shell dpm set-profile-owner --user <USER_ID> ${context.packageName}/.MyDeviceAdminReceiver"

        AlertDialog.Builder(activity)
            .setTitle("Manual Setup (ADB)")
            .setMessage(
                "If the automatic setup failed (asked for code/IT admin), do this via PC:\n\n" +
                "1. Connect phone via USB debugging\n" +
                "2. Run these commands:\n\n$cmd\n\n" +
                "Replace <USER_ID> with the ID shown by the first command (usually 10, 11, or 12)."
            )
            .setPositiveButton("Copy Commands") { _, _ ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("adb", cmd))
                Toast.makeText(context, "Commands copied!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ==================== App Management ====================

    fun hideAppInProfile(packageName: String): Boolean {
        if (!isProfileOwner()) return false
        return try { dpm.setApplicationHidden(adminComponent, packageName, true); true } catch (e: Exception) { false }
    }

    fun unhideAppInProfile(packageName: String): Boolean {
        if (!isProfileOwner()) return false
        return try { dpm.setApplicationHidden(adminComponent, packageName, false); true } catch (e: Exception) { false }
    }

    fun installExistingPackage(packageName: String): Boolean {
        if (!isProfileOwner() || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try { dpm.installExistingPackage(adminComponent, packageName) } catch (e: Exception) { false }
    }

    // ==================== Debug ====================

    fun getDebugInfo(): String {
        return "Device: ${Build.MANUFACTURER} ${Build.MODEL}\n" +
               "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
               "Private Space: ${supportsPrivateSpace()}\n" +
               "Owner: ${isProfileOwner()}\n" +
               "Has Profile: ${hasWorkProfile()}\n" +
               "Hidden: ${isProfileHidden()}"
    }
}
