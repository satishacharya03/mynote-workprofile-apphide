package com.workprofile.launcher

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log

class MyDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        private const val TAG = "DeviceAdminReceiver"

        // Kept for compatibility with existing callers.
        const val ACTION_SANDBOX_COMMAND = SandboxContract.ACTION_SANDBOX_COMMAND

        private val NEVER_HIDE_PACKAGES = setOf(
            "android",
            "com.android.settings",
            "com.android.systemui",
            "com.android.vending",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.providers.downloads",
            "com.android.providers.media",
            "com.android.providers.contacts",
            "com.android.providers.settings",
            "com.android.providers.telephony",
            "com.android.providers.calendar"
        )

        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, MyDeviceAdminReceiver::class.java)
        }

        fun shouldNeverHide(packageName: String, selfPackage: String): Boolean {
            if (packageName == selfPackage) return true
            if (packageName in NEVER_HIDE_PACKAGES) return true
            if (packageName.startsWith("com.android.providers.")) return true
            if (packageName.startsWith("com.google.android.gms")) return true
            return false
        }

        fun setupCrossProfileFilter(context: Context) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = getComponentName(context)
            if (!dpm.isProfileOwnerApp(context.packageName)) return

            runCatching {
                dpm.clearCrossProfileIntentFilters(admin)
                addFilter(dpm, admin, SandboxContract.ACTION_SANDBOX_COMMAND)
                addFilter(dpm, admin, SandboxContract.ACTION_LOCK_PROFILE)
                Log.i(TAG, "Cross-profile intent filters configured")
            }.onFailure {
                Log.e(TAG, "Failed to configure cross-profile filters: ${it.message}")
            }
        }

        private fun addFilter(dpm: DevicePolicyManager, admin: ComponentName, action: String) {
            val filter = IntentFilter().apply {
                addAction(action)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            dpm.addCrossProfileIntentFilter(
                admin,
                filter,
                DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED or
                    DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
            )
        }
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = getComponentName(context)

        runCatching {
            dpm.setProfileName(admin, "Private Space")
            dpm.setProfileEnabled(admin)

            context.getSharedPreferences(ProfileManager.PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("profile_provisioned", true)
                .apply()

            enableRequiredSystemApps(dpm, admin)
            setupCrossProfileFilter(context)
            Log.i(TAG, "Managed profile provisioning finished")
        }.onFailure {
            Log.e(TAG, "Provisioning callback failed: ${it.message}", it)
        }
    }

    override fun onEnabled(context: Context, intent: Intent) {
        Log.i(TAG, "Device admin enabled")
        setupCrossProfileFilter(context)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Log.i(TAG, "Device admin disabled")
    }

    private fun enableRequiredSystemApps(dpm: DevicePolicyManager, admin: ComponentName) {
        val packages = listOf(
            "com.android.vending",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.providers.downloads",
            "com.android.settings"
        )

        for (pkg in packages) {
            runCatching { dpm.enableSystemApp(admin, pkg) }
                .onFailure { Log.d(TAG, "Could not enable $pkg: ${it.message}") }
        }
    }
}
