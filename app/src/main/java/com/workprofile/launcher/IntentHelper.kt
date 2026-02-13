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
        if (tryInvokeTwoArg(context, intent, user)) return
        if (tryInvokeThreeArg(context, intent, user)) return
        throw IllegalStateException("Unable to call startActivityAsUser for $user")
    }

    private fun tryInvokeTwoArg(context: Context, intent: Intent, user: UserHandle): Boolean {
        return runCatching {
            findMethod(context, "startActivityAsUser", Intent::class.java, UserHandle::class.java)
                ?.invoke(context, intent, user)
                ?: error("Method startActivityAsUser(Intent, UserHandle) not found")
            Log.d(TAG, "Launched activity as user (2 args): $user")
            true
        }.getOrElse {
            Log.w(TAG, "2-arg startActivityAsUser unavailable: ${it.message}")
            false
        }
    }

    private fun tryInvokeThreeArg(context: Context, intent: Intent, user: UserHandle): Boolean {
        return runCatching {
            findMethod(
                context,
                "startActivityAsUser",
                Intent::class.java,
                Bundle::class.java,
                UserHandle::class.java
            )?.invoke(context, intent, null, user)
                ?: error("Method startActivityAsUser(Intent, Bundle, UserHandle) not found")
            Log.d(TAG, "Launched activity as user (3 args): $user")
            true
        }.getOrElse {
            Log.e(TAG, "3-arg startActivityAsUser unavailable: ${it.message}")
            false
        }
    }

    private fun findMethod(context: Context, name: String, vararg parameterTypes: Class<*>): java.lang.reflect.Method? {
        var type: Class<*>? = context.javaClass
        while (type != null) {
            try {
                val method = type.getMethod(name, *parameterTypes)
                method.isAccessible = true
                return method
            } catch (_: NoSuchMethodException) {
            }
            try {
                val method = type.getDeclaredMethod(name, *parameterTypes)
                method.isAccessible = true
                return method
            } catch (_: NoSuchMethodException) {
            }
            type = type.superclass
        }
        return null
    }
}
