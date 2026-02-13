package com.workprofile.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.UserHandle
import android.util.Log

object CrossProfileBridge {
    private const val TAG = "CrossProfileBridge"

    fun sendToOtherProfile(
        context: Context,
        command: String,
        apps: List<String> = emptyList(),
        extras: (Intent.() -> Unit)? = null
    ): Boolean {
        val target = ProfileUsers.commandTarget(context) ?: return false
        return sendToUser(context, target, command, apps, extras)
    }

    fun sendToUser(
        context: Context,
        targetUser: UserHandle,
        command: String,
        apps: List<String> = emptyList(),
        extras: (Intent.() -> Unit)? = null
    ): Boolean {
        val intent = Intent(SandboxContract.ACTION_SANDBOX_COMMAND).apply {
            setClass(context, ProfileControlActivity::class.java)
            addCategory(Intent.CATEGORY_DEFAULT)
            putExtra(SandboxContract.EXTRA_COMMAND, command)
            if (apps.isNotEmpty()) {
                putStringArrayListExtra(SandboxContract.EXTRA_APP_LIST, ArrayList(apps))
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            extras?.invoke(this)
        }

        return runCatching {
            IntentHelper.startActivityAsUser(context, intent, targetUser)
            true
        }.getOrElse {
            Log.w(TAG, "Cross-profile send failed for $command: ${it.message}")
            fallbackByAlias(context, targetUser, command)
        }
    }

    private fun fallbackByAlias(context: Context, targetUser: UserHandle, command: String): Boolean {
        val aliasName = when (command) {
            SandboxContract.CMD_HIDE -> "ProfileControlHide"
            SandboxContract.CMD_UNHIDE -> "ProfileControlUnhide"
            SandboxContract.CMD_LOCK_PROFILE -> "ProfileControlLock"
            else -> return false
        }

        return runCatching {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            val component = ComponentName(context.packageName, "${context.packageName}.$aliasName")
            launcherApps.startMainActivity(component, targetUser, null, null)
            true
        }.getOrElse {
            Log.e(TAG, "Alias fallback failed for $command: ${it.message}")
            false
        }
    }
}
