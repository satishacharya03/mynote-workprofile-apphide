package com.workprofile.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class SecretCodeReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "SecretCodeReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val dialedCode = intent.data?.host
        if (dialedCode.isNullOrBlank()) return

        val prefs = context.getSharedPreferences(SandboxContract.PREF_WORK, Context.MODE_PRIVATE)
        val savedCode = prefs.getString(SandboxContract.KEY_SECRET_CODE, SandboxContract.DEFAULT_SECRET_CODE)
            ?: SandboxContract.DEFAULT_SECRET_CODE

        if (dialedCode != savedCode) {
            Log.d(TAG, "Secret code mismatch: $dialedCode")
            return
        }

        val launchIntent = Intent(context, PasswordActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        }
        context.startActivity(launchIntent)
        Log.i(TAG, "Secret code accepted and password screen opened")
    }
}
