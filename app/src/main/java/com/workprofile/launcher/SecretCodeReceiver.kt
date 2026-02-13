package com.workprofile.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Receives secret dialer code broadcasts on Android 8.0+.
 * Supports both legacy and modern secret code actions.
 * Opens the MainActivity when the correct code is dialed.
 */
class SecretCodeReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "SecretCodeReceiver"
        private const val PREF_NAME = "work_profile_prefs"
        private const val KEY_SECRET_CODE = "secret_code"
        private const val DEFAULT_CODE = "3636"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val host = intent.data?.host

        Log.i(TAG, "Secret code broadcast received: action=$action, host=$host")

        // Get user-configured code
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val savedCode = prefs.getString(KEY_SECRET_CODE, DEFAULT_CODE) ?: DEFAULT_CODE

        // Check if the dialed code matches (default or user-set)
        if (host == DEFAULT_CODE || host == savedCode) {
            Log.i(TAG, "Secret code matched! Opening app.")

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            context.startActivity(launchIntent)
        } else {
            Log.d(TAG, "Code '$host' does not match saved code '$savedCode'")
        }
    }
}
