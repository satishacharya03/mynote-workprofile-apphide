package com.workprofile.launcher

import android.content.Context
import android.content.Intent
import android.util.Log
import java.security.MessageDigest

/**
 * PasswordManager - Manages password + security Q&A for sandbox access.
 * Stores hashed password and security answer in SharedPreferences.
 */
class PasswordManager(private val context: Context) {

    companion object {
        private const val TAG = "PasswordManager"
        private const val PREF_NAME = "sandbox_password_prefs"
        private const val KEY_PASSWORD_HASH = "password_hash"
        private const val KEY_SECURITY_QUESTION = "security_question"
        private const val KEY_SECURITY_ANSWER_HASH = "security_answer_hash"
    }

    private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** Check if a password has been set (first time setup needed or not) */
    fun isPasswordSet(): Boolean {
        return prefs.getString(KEY_PASSWORD_HASH, null) != null
    }

    /** Set password + security Q&A (first-time setup) */
    fun setPassword(password: String, securityQuestion: String, securityAnswer: String) {
        val passHash = hashString(password)
        val answerHash = hashString(securityAnswer.lowercase().trim())
        
        prefs.edit()
            .putString(KEY_PASSWORD_HASH, passHash)
            .putString(KEY_SECURITY_QUESTION, securityQuestion)
            .putString(KEY_SECURITY_ANSWER_HASH, answerHash)
            .apply()
        Log.i(TAG, "Password + security Q&A saved")
        
        syncToWorkProfile(passHash, securityQuestion, answerHash)
    }

    /** Verify entered password against stored hash */
    fun verifyPassword(password: String): Boolean {
        val storedHash = prefs.getString(KEY_PASSWORD_HASH, null) ?: return false
        return hashString(password) == storedHash
    }

    /** Get the stored security question for password reset */
    fun getSecurityQuestion(): String {
        return prefs.getString(KEY_SECURITY_QUESTION, "What is your pet's name?") ?: "What is your pet's name?"
    }

    /** Verify security answer for password reset */
    fun verifySecurityAnswer(answer: String): Boolean {
        val storedHash = prefs.getString(KEY_SECURITY_ANSWER_HASH, null) ?: return false
        return hashString(answer.lowercase().trim()) == storedHash
    }

    /** Reset password (after security answer verification) */
    fun resetPassword(newPassword: String) {
        val passHash = hashString(newPassword)
        prefs.edit()
            .putString(KEY_PASSWORD_HASH, passHash)
            .apply()
        Log.i(TAG, "Password reset successfully")
        
        // Sync reset password (keep old security question/answer)
        syncToWorkProfile(passHash, getSecurityQuestion(), prefs.getString(KEY_SECURITY_ANSWER_HASH, ""))
    }

    private fun syncToWorkProfile(hash: String, question: String, answerHash: String?) {
        try {
            val um = context.getSystemService(Context.USER_SERVICE) as android.os.UserManager
            val self = android.os.Process.myUserHandle()
            val other = um.userProfiles.find { it != self } ?: return
            
            val intent = Intent(MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND).apply {
                setClass(context, ProfileControlActivity::class.java)
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(ProfileControlActivity.EXTRA_COMMAND, ProfileControlActivity.CMD_SYNC_PASSWORD)
                putExtra(ProfileControlActivity.EXTRA_PASS_HASH, hash)
                putExtra(ProfileControlActivity.EXTRA_SEC_QUESTION, question)
                putExtra(ProfileControlActivity.EXTRA_SEC_ANSWER_HASH, answerHash)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            IntentHelper.startActivityAsUser(context, intent, other)
            Log.i(TAG, "Sync signal sent to $other")
        } catch (e: Exception) { Log.e(TAG, "Sync failed: ${e.message}") }
    }

    /** SHA-256 hash of a string */
    private fun hashString(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
