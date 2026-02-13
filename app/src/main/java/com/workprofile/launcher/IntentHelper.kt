package com.workprofile.launcher

import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.util.Log

object IntentHelper {
    private const val TAG = "IntentHelper"

    /**
     * Launch an activity as a specific user using reflection on Context.startActivityAsUser.
     * This is required because the API is hidden (@hide).
     */
    fun startActivityAsUser(context: Context, intent: Intent, user: UserHandle) {
        try {
            // Method signature: startActivityAsUser(Intent, UserHandle)
            val method = Context::class.java.getMethod("startActivityAsUser", Intent::class.java, UserHandle::class.java)
            method.invoke(context, intent, user)
            Log.d(TAG, "Launched activity as user: $user")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch as user via reflection: ${e.message}")
            e.printStackTrace()
            
            // Fallback: try standarad startActivity, hoping the intent action is cross-profile enabled
            // and the system resolves it correctly.
            try {
                context.startActivity(intent)
                Log.w(TAG, "Fallback: launched using standard startActivity")
            } catch (e2: Exception) {
                Log.e(TAG, "Fallback failed: ${e2.message}")
            }
        }
    }
}
