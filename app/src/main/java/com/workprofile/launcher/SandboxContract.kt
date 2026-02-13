package com.workprofile.launcher

object SandboxContract {
    const val ACTION_SANDBOX_COMMAND = "com.workprofile.launcher.SANDBOX_COMMAND"
    const val ACTION_LOCK_PROFILE = "com.workprofile.launcher.LOCK_PROFILE"

    const val EXTRA_COMMAND = "command"
    const val EXTRA_APP_LIST = "app_list"

    const val EXTRA_PASS_HASH = "pass_hash"
    const val EXTRA_SECRET_CODE = "secret_code"
    const val EXTRA_SEC_QUESTION = "sec_question"
    const val EXTRA_SEC_ANSWER_HASH = "sec_answer_hash"

    const val EXTRA_NOTE_ID = "note_id"
    const val EXTRA_NOTE_TITLE = "note_title"
    const val EXTRA_NOTE_CONTENT = "note_content"
    const val EXTRA_NOTE_DELETED = "note_deleted"

    const val CMD_HIDE = "hide"
    const val CMD_UNHIDE = "unhide"
    const val CMD_INSTALL = "install"
    const val CMD_LOCK_PROFILE = "lock_profile"
    const val CMD_SYNC_PASSWORD = "sync_password"
    const val CMD_SYNC_SECRET_CODE = "sync_secret_code"
    const val CMD_SYNC_APPS = "sync_apps"
    const val CMD_SYNC_NOTES = "sync_notes"

    const val PREF_WORK = "work_profile_prefs"
    const val KEY_SECRET_CODE = "secret_code"

    const val PREF_SANDBOX_APPS = "sandbox_apps"
    const val KEY_SELECTED_APPS = "selected_apps"

    const val PREF_PASSWORD = "sandbox_password_prefs"
    const val KEY_PASSWORD_HASH = "password_hash"
    const val KEY_SECURITY_QUESTION = "security_question"
    const val KEY_SECURITY_ANSWER_HASH = "security_answer_hash"

    const val PREF_PROFILE_CACHE = "profile_control_cache"
    const val KEY_CACHED_APPS = "cached_sandbox_apps"
    const val KEY_FILTER_SETUP = "cross_profile_filter_done"

    const val DEFAULT_SECRET_CODE = "12345"
}
