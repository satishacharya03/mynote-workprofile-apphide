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
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

class ProfileManager(private val context: Context) {

    companion object {
        private const val TAG = "ProfileManager"
        const val REQUEST_PROVISION_PROFILE = 1001
        const val PREF_NAME = SandboxContract.PREF_WORK
    }

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    private val adminComponent: ComponentName = MyDeviceAdminReceiver.getComponentName(context)

    fun supportsPrivateSpace(): Boolean = Build.VERSION.SDK_INT >= 35

    fun hasAnySecondaryProfile(): Boolean = ProfileUsers.otherProfile(context) != null

    fun openPrivateSpaceSettings(activity: Activity) {
        val privateSpaceIntent = Intent("android.settings.PRIVATE_SPACE_SETTINGS")
        if (privateSpaceIntent.resolveActivity(context.packageManager) != null) {
            activity.startActivity(privateSpaceIntent)
            return
        }

        runCatching { activity.startActivity(Intent(Settings.ACTION_PRIVACY_SETTINGS)) }
            .onFailure { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    fun isProfileOwner(): Boolean = dpm.isProfileOwnerApp(context.packageName)

    fun isAdminActive(): Boolean = dpm.isAdminActive(adminComponent)

    fun getSecondaryProfileHandle() = ProfileUsers.otherProfile(context)

    fun hasWorkProfile(): Boolean = hasAnySecondaryProfile()

    fun isAppInstalledInWorkProfile(): Boolean {
        val appProfile = ProfileUsers.profileWithApp(context, context.packageName) ?: return false
        return runCatching {
            launcherApps.getActivityList(context.packageName, appProfile).isNotEmpty()
        }.getOrDefault(false)
    }

    fun isManagedProfileSupported(): Boolean {
        return context.packageManager.hasSystemFeature("android.software.managed_users")
    }

    fun hideProfile() {
        if (isProfileOwner()) {
            ProfileUsers.requestQuietMode(context, Process.myUserHandle(), true)
            return
        }

        CrossProfileBridge.sendToOtherProfile(context, SandboxContract.CMD_LOCK_PROFILE)
    }

    fun showProfile() {
        val target = ProfileUsers.commandTarget(context) ?: return
        ProfileUsers.requestQuietMode(context, target, false)
    }

    fun isProfileHidden(): Boolean {
        val target = ProfileUsers.commandTarget(context) ?: return false
        return ProfileUsers.isQuietMode(context, target)
    }

    fun enableProfile() {
        if (!isProfileOwner()) return
        runCatching { dpm.setProfileEnabled(adminComponent) }
    }

    fun provisionWorkProfile(activity: Activity) {
        val intent = Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, adminComponent)
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true)
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED, false)
        }

        if (intent.resolveActivity(context.packageManager) != null) {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, REQUEST_PROVISION_PROFILE)
            return
        }

        Toast.makeText(context, "Cannot start setup automatically", Toast.LENGTH_SHORT).show()
        showAdbDialog(activity)
    }

    fun showAdbDialog(activity: Activity) {
        val cmd = "adb shell pm create-user --profileOf 0 --managed \"Private Space\"\n" +
            "adb shell dpm set-profile-owner --user <USER_ID> ${context.packageName}/.MyDeviceAdminReceiver"

        AlertDialog.Builder(activity)
            .setTitle("Manual Setup (ADB)")
            .setMessage(
                "If automatic setup fails, run:\n\n$cmd\n\n" +
                    "Replace <USER_ID> with the ID returned by the first command."
            )
            .setPositiveButton("Copy Commands") { _, _ ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("adb", cmd))
                Toast.makeText(context, "Commands copied", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    fun hideAppInProfile(packageName: String): Boolean {
        if (!isProfileOwner()) return false
        return runCatching {
            dpm.setApplicationHidden(adminComponent, packageName, true)
            true
        }.getOrDefault(false)
    }

    fun unhideAppInProfile(packageName: String): Boolean {
        if (!isProfileOwner()) return false
        return runCatching {
            dpm.setApplicationHidden(adminComponent, packageName, false)
            true
        }.getOrDefault(false)
    }

    fun installExistingPackage(packageName: String): Boolean {
        if (!isProfileOwner() || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return runCatching { dpm.installExistingPackage(adminComponent, packageName) }.getOrDefault(false)
    }

    fun getDebugInfo(): String {
        val otherProfile = ProfileUsers.otherProfile(context)
        val appProfile = ProfileUsers.profileWithApp(context, context.packageName)
        return buildString {
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Profile Owner: ${isProfileOwner()}")
            appendLine("Admin Active: ${isAdminActive()}")
            appendLine("Has Secondary Profile: ${hasAnySecondaryProfile()}")
            appendLine("Profile Handle: $otherProfile")
            appendLine("Profile With App: $appProfile")
            appendLine("Profile Hidden: ${isProfileHidden()}")
            append("Private Space Supported: ${supportsPrivateSpace()}")
        }
    }
}
