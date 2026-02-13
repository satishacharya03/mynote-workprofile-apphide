package com.workprofile.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import android.util.Log

object IntentHelper {
    private const val TAG = "IntentHelper"

    /**
     * Launch an activity as a specific user using reflection on Context.startActivityAsUser.
     * This is required because the API is hidden (@hide).
     */
    fun startActivityAsUser(context: Context, intent: Intent, user: UserHandle) {
        // Signature used on many builds: startActivityAsUser(Intent, UserHandle)
        runCatching {
            val method = context.javaClass.getMethod(
                "startActivityAsUser",
                Intent::class.java,
                UserHandle::class.java
            )
            method.invoke(context, intent, user)
            Log.d(TAG, "Launched activity as user (2 args): $user")
            return
        }.onFailure {
            Log.w(TAG, "2-arg startActivityAsUser unavailable: ${it.message}")
        }

        // Alternate signature used on some builds: startActivityAsUser(Intent, Bundle, UserHandle)
        runCatching {
            val method = context.javaClass.getMethod(
                "startActivityAsUser",
                Intent::class.java,
                Bundle::class.java,
                UserHandle::class.java
            )
            method.invoke(context, intent, null, user)
            Log.d(TAG, "Launched activity as user (3 args): $user")
            return
        }.onFailure {
            Log.e(TAG, "3-arg startActivityAsUser unavailable: ${it.message}")
        }

        throw IllegalStateException("Unable to start activity as user $user")
    }
}
