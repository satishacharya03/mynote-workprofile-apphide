package com.workprofile.launcher

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

object ProfileUsers {

    fun currentUser(): UserHandle = Process.myUserHandle()

    fun otherProfiles(context: Context): List<UserHandle> {
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        val me = currentUser()
        return userManager.userProfiles.filter { it != me }
    }

    fun otherProfile(context: Context): UserHandle? = otherProfiles(context).firstOrNull()

    fun profileWithApp(context: Context, packageName: String = context.packageName): UserHandle? {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        for (profile in otherProfiles(context)) {
            val hasApp = runCatching {
                launcherApps.getActivityList(packageName, profile).isNotEmpty()
            }.getOrDefault(false)
            if (hasApp) return profile
        }
        return null
    }

    fun commandTarget(context: Context): UserHandle? {
        return profileWithApp(context) ?: otherProfile(context)
    }

    fun isCurrentManagedProfile(context: Context): Boolean {
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        return runCatching { userManager.isManagedProfile }.getOrDefault(false)
    }

    fun isQuietMode(context: Context, user: UserHandle): Boolean {
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        return runCatching { userManager.isQuietModeEnabled(user) }.getOrDefault(false)
    }

    fun requestQuietMode(context: Context, user: UserHandle, enabled: Boolean): Boolean {
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        return runCatching { userManager.requestQuietModeEnabled(enabled, user) }.getOrDefault(false)
    }
}
