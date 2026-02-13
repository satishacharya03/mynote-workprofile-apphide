package com.workprofile.launcher

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log

/**
 * Device Admin Receiver — acts as Profile Owner inside the Work Profile.
 *
 * On provisioning:
 * 1. Enables the profile
 * 2. Enables essential system apps (Play Store etc.)
 * 3. Sets up cross-profile intent filters so the personal profile
 *    can send sandbox app lists to the work profile
 * 4. Does NOT hide all apps — only sandbox-selected apps get hidden
 */
class MyDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        private const val TAG = "DeviceAdminReceiver"

        /** Custom action for cross-profile sandbox commands */
        const val ACTION_SANDBOX_COMMAND = "com.workprofile.launcher.SANDBOX_COMMAND"

        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, MyDeviceAdminReceiver::class.java)
        }

        /** Packages that must NEVER be hidden — system-critical */
        val NEVER_HIDE = setOf(
            "com.android.vending",              // Play Store
            "com.google.android.gms",           // Play Services
            "com.google.android.gsf",           // Google Services Framework
            "com.android.providers.downloads",
            "com.android.providers.media",
            "com.android.providers.contacts",
            "com.android.providers.settings",
            "com.android.providers.telephony",
            "com.android.providers.calendar",
            "com.android.settings",
            "com.android.systemui",
            "android",
        )

        fun shouldNeverHide(pkg: String, selfPkg: String): Boolean {
            if (pkg == selfPkg) return true
            if (pkg in NEVER_HIDE) return true
            if (pkg.startsWith("com.android.providers.")) return true
            if (pkg.startsWith("com.google.android.gms")) return true
            return false
        }

        /**
         * Set up cross-profile intent filter so personal profile can
         * send SANDBOX_COMMAND intents to the work profile.
         * Safe to call multiple times — previous filters are cleared first.
         */
        fun setupCrossProfileFilter(context: Context) {
            try {
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                val admin = getComponentName(context)

                if (!dpm.isProfileOwnerApp(context.packageName)) return

                // Clear old filters and re-add
                dpm.clearCrossProfileIntentFilters(admin)

                val filter = IntentFilter()
                filter.addAction(ACTION_SANDBOX_COMMAND)
                filter.addCategory(Intent.CATEGORY_DEFAULT)

                dpm.addCrossProfileIntentFilter(
                    admin, filter,
                    DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED or
                    DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
                )
                Log.i(TAG, "Cross-profile intent filter set up successfully")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set up cross-profile filter: ${e.message}")
            }
        }
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        Log.i(TAG, "=== Work Profile provisioning complete ===")

        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = getComponentName(context)

        try {
            // 1. Name + enable the profile
            dpm.setProfileName(admin, "Private Space")
            dpm.setProfileEnabled(admin)
            Log.i(TAG, "Profile enabled")

            // 2. Mark as provisioned
            val prefs = context.getSharedPreferences(ProfileManager.PREF_NAME, Context.MODE_PRIVATE)
            prefs.edit().putBoolean("profile_provisioned", true).apply()

            // 3. Enable essential system apps
            enableDefaultApps(context, dpm, admin)

            // 4. Set up cross-profile intent filters
            setupCrossProfileFilter(context)

            // 5. DO NOT hide all apps — only sandbox apps will be hidden selectively
            Log.i(TAG, "Provisioning complete — apps stay visible, selective hiding ready")

        } catch (e: Exception) {
            Log.e(TAG, "Error during provisioning: ${e.message}", e)
        }
    }

    private fun enableDefaultApps(context: Context, dpm: DevicePolicyManager, admin: ComponentName) {
        val systemApps = listOf(
            "com.android.vending",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.providers.downloads",
            "com.android.settings",
        )
        for (pkg in systemApps) {
            try {
                dpm.enableSystemApp(admin, pkg)
                Log.d(TAG, "Enabled: $pkg")
            } catch (e: Exception) {
                Log.d(TAG, "Could not enable $pkg: ${e.message}")
            }
        }
    }

    override fun onEnabled(context: Context, intent: Intent) {
        Log.i(TAG, "Device admin enabled")
        // Also set up filters when admin is enabled (covers updates/re-enables)
        setupCrossProfileFilter(context)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Log.i(TAG, "Device admin disabled")
    }
}
