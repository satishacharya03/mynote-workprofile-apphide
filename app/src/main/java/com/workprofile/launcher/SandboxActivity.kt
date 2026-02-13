package com.workprofile.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton

class SandboxActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "SandboxActivity"
        private const val PREF_NAME = "sandbox_apps"
        private const val KEY_APPS = "selected_apps"
        private const val WAKE_DELAY = 1500L
    }

    private lateinit var launcherApps: LauncherApps
    private lateinit var userManager: UserManager
    private lateinit var rvApps: RecyclerView
    private lateinit var emptyState: LinearLayout
    private lateinit var tvAppCount: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var hasUnhidden = false
    private val hideRunnable = Runnable { 
        if (hasUnhidden) { 
            sendCmd("hide")
            hasUnhidden = false 
            Log.i(TAG, "Delayed hide executed")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sandbox)
        excludeFromRecents()
        launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        userManager = getSystemService(Context.USER_SERVICE) as UserManager
        rvApps = findViewById(R.id.rvApps)
        emptyState = findViewById(R.id.emptyState)
        tvAppCount = findViewById(R.id.tvAppCount)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.btnAddApps).setOnClickListener { openAppPicker() }
        findViewById<ImageButton>(R.id.btnPlayStore).setOnClickListener { openPlayStore() }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener { openSettings() }
        findViewById<MaterialButton>(R.id.btnAddAppsEmpty).setOnClickListener { openAppPicker() }
        findViewById<MaterialButton>(R.id.btnPlayStoreEmpty).setOnClickListener { openPlayStore() }
        rvApps.layoutManager = GridLayoutManager(this, 4)
    }

    override fun onResume() {
        super.onResume()
        excludeFromRecents()
        val wp = workProfile()
        
        // Always cancel any pending hide to prevent race conditions
        handler.removeCallbacks(hideRunnable)
        
        if (wp != null) {
            val quiet = try { userManager.isQuietModeEnabled(wp) } catch (_: Exception) { false }
            
            if (quiet) {
                // If profile is quiet, we must wake it up
                try { userManager.requestQuietModeEnabled(false, wp) } catch (_: Exception) {}
                
                // Wait for wake-up before unhiding
                handler.postDelayed({ 
                    if (!isFinishing && !isDestroyed) {
                        sendCmd("unhide")
                        loadApps(retry = 3) 
                    }
                }, WAKE_DELAY)
            } else {
                // Profile is awake, unhide immediately
                sendCmd("unhide")
                loadApps(retry = 1)
            }
        } else {
            loadApps(retry = 0)
        }
    }

    override fun onStop() {
        super.onStop()
        // CRITICAL: When leaving Sandbox, hide everything immediately
        // This fixes the "Apps visible in Launcher" bug
        val wp = workProfile()
        if (wp != null && !isFinishing) {
             sendCmd("hide")
             Log.i(TAG, "onStop: Apps hidden")
        }
    }

    private fun sendCmd(cmd: String) {
        val apps = savedApps().toList()
        if (apps.isEmpty()) return
        val wp = workProfile() ?: return

        // Try cross-profile intent with extras first, explicit targeting
        try {
            val intent = Intent(MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND).apply {
                setClass(this@SandboxActivity, ProfileControlActivity::class.java)
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(ProfileControlActivity.EXTRA_COMMAND, cmd)
                putStringArrayListExtra(ProfileControlActivity.EXTRA_APP_LIST, ArrayList(apps))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            IntentHelper.startActivityAsUser(this, intent, wp)
            Log.i(TAG, "Cross-profile $cmd sent (${apps.size} apps) to $wp")
            return
        } catch (e: Exception) { Log.w(TAG, "Cross-profile failed: ${e.message}") }
        
        // Fallback: activity-alias via LauncherApps
        try {
            val alias = if (cmd == "hide") "ProfileControlHide" else "ProfileControlUnhide"
            launcherApps.startMainActivity(
                android.content.ComponentName(this, "$packageName.$alias"), wp, null, null)
        } catch (e: Exception) { Log.e(TAG, "Alias fallback failed: ${e.message}") }
    }

    private fun loadApps(retry: Int = 0) {
        val pkgs = savedApps()
        if (pkgs.isEmpty()) { emptyState.visibility = View.VISIBLE; rvApps.visibility = View.GONE; tvAppCount.text = "0 apps"; return }
        
        val apps = mutableListOf<LauncherActivityInfo>()
        val wp = workProfile() ?: Process.myUserHandle()
        
        for (p in pkgs) {
            try { 
                launcherApps.getActivityList(p, wp).firstOrNull()?.let { apps.add(it) } 
            } catch (_: Exception) {}
        }

        if (apps.isEmpty()) { 
            if (retry > 0) {
                // If empty, apps might still be hidden. Retry after short delay.
                Log.d(TAG, "Apps list empty, retrying (${retry} left)...")
                handler.postDelayed({ loadApps(retry - 1) }, 500)
                return
            }
            emptyState.visibility = View.VISIBLE; rvApps.visibility = View.GONE; tvAppCount.text = "0 apps" 
        } else { 
            emptyState.visibility = View.GONE; rvApps.visibility = View.VISIBLE; tvAppCount.text = "${apps.size} apps"
            rvApps.adapter = AppAdapter(apps) { launchApp(it) } 
        }
    }

    private fun openAppPicker() { startActivity(Intent(this, AppPickerActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY) }) }
    private fun openPlayStore() { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }) } catch (_: Exception) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store"))) }
        catch (_: Exception) { Toast.makeText(this, "Cannot open Play Store", Toast.LENGTH_SHORT).show() } } }
    private fun excludeFromRecents() {
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            for (task in am.appTasks) {
                task.setExcludeFromRecents(true)
            }
        } catch (e: Exception) {}
    }

    private fun openSettings() { startActivity(Intent(this, SettingsActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY) }) }
    private fun launchApp(info: LauncherActivityInfo) {
        try {
            // 1. Ensure app is enabled (unhidden) so it can launch
            // We use 'unhide' which enables the package
            sendCmd("unhide")
            
            // 2. Launch the app
            launcherApps.startMainActivity(info.componentName, info.user, null, null)
            
            // 3. Stealth: We DO NOT hide immediately here anymore because
            // onStop() will handle the hiding when this activity goes background.
            // This prevents the "launch -> immediate hide -> crash/close" race condition.
            
        } catch (_: Exception) {
            Toast.makeText(this, "Failed to launch", Toast.LENGTH_SHORT).show()
        }
    }

    private fun savedApps(): Set<String> = getSharedPreferences(PREF_NAME, MODE_PRIVATE).getStringSet(KEY_APPS, emptySet()) ?: emptySet()

    private fun workProfile(): UserHandle? {
        val um = getSystemService(Context.USER_SERVICE) as UserManager
        // Return the profile that is NOT the current user (assuming 2 profiles: Personal & Work)
        return um.userProfiles.firstOrNull { it != Process.myUserHandle() }
    }
}
