package com.workprofile.launcher

import android.content.Context
import android.util.Log
import java.security.MessageDigest

class PasswordManager(private val context: Context) {

    companion object {
        private const val TAG = "PasswordManager"
    }

    private val prefs = context.getSharedPreferences(SandboxContract.PREF_PASSWORD, Context.MODE_PRIVATE)

    fun isPasswordSet(): Boolean = prefs.getString(SandboxContract.KEY_PASSWORD_HASH, null) != null

    fun setPassword(password: String, securityQuestion: String, securityAnswer: String) {
        val passHash = hash(password)
        val answerHash = hash(securityAnswer.lowercase().trim())

        prefs.edit()
            .putString(SandboxContract.KEY_PASSWORD_HASH, passHash)
            .putString(SandboxContract.KEY_SECURITY_QUESTION, securityQuestion)
            .putString(SandboxContract.KEY_SECURITY_ANSWER_HASH, answerHash)
            .apply()

        syncToOtherProfile(passHash, securityQuestion, answerHash)
    }

    fun verifyPassword(password: String): Boolean {
        val stored = prefs.getString(SandboxContract.KEY_PASSWORD_HASH, null) ?: return false
        return hash(password) == stored
    }

    fun getSecurityQuestion(): String {
        return prefs.getString(SandboxContract.KEY_SECURITY_QUESTION, "What is your pet's name?")
            ?: "What is your pet's name?"
    }

    fun verifySecurityAnswer(answer: String): Boolean {
        val stored = prefs.getString(SandboxContract.KEY_SECURITY_ANSWER_HASH, null) ?: return false
        return hash(answer.lowercase().trim()) == stored
    }

    fun resetPassword(newPassword: String) {
        val passHash = hash(newPassword)
        prefs.edit().putString(SandboxContract.KEY_PASSWORD_HASH, passHash).apply()

        syncToOtherProfile(
            passHash,
            getSecurityQuestion(),
            prefs.getString(SandboxContract.KEY_SECURITY_ANSWER_HASH, "")
        )
    }

    private fun syncToOtherProfile(hash: String, question: String, answerHash: String?) {
        val target = ProfileUsers.commandTarget(context) ?: return
        val sent = CrossProfileBridge.sendToUser(
            context = context,
            targetUser = target,
            command = SandboxContract.CMD_SYNC_PASSWORD,
            extras = {
                putExtra(SandboxContract.EXTRA_PASS_HASH, hash)
                putExtra(SandboxContract.EXTRA_SEC_QUESTION, question)
                putExtra(SandboxContract.EXTRA_SEC_ANSWER_HASH, answerHash)
            }
        )
        if (!sent) {
            Log.w(TAG, "Password sync failed")
        }
    }

    private fun hash(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
