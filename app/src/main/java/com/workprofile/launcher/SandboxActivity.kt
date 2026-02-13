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
        private const val WAKE_DELAY_MS = 1500L
        private const val HIDE_DELAY_MS = 600L
    }

    private lateinit var launcherApps: LauncherApps
    private lateinit var rvApps: RecyclerView
    private lateinit var emptyState: LinearLayout
    private lateinit var tvAppCount: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var hasUnhidden = false
    private val delayedHide = Runnable {
        if (hasUnhidden) {
            sendCommand(SandboxContract.CMD_HIDE)
            hasUnhidden = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sandbox)

        launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        rvApps = findViewById(R.id.rvApps)
        emptyState = findViewById(R.id.emptyState)
        tvAppCount = findViewById(R.id.tvAppCount)

        rvApps.layoutManager = GridLayoutManager(this, 4)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.btnAddApps).setOnClickListener { openAppPicker() }
        findViewById<ImageButton>(R.id.btnPlayStore).setOnClickListener { openPlayStore() }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener { openSettings() }
        findViewById<MaterialButton>(R.id.btnAddAppsEmpty).setOnClickListener { openAppPicker() }
        findViewById<MaterialButton>(R.id.btnPlayStoreEmpty).setOnClickListener { openPlayStore() }
    }

    override fun onResume() {
        super.onResume()
        excludeFromRecents()
        handler.removeCallbacks(delayedHide)

        val target = workProfile()
        if (target != null && ProfileUsers.isQuietMode(this, target)) {
            ProfileUsers.requestQuietMode(this, target, false)
            handler.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    sendCommand(SandboxContract.CMD_UNHIDE)
                    loadApps(retry = 3)
                }
            }, WAKE_DELAY_MS)
        } else {
            sendCommand(SandboxContract.CMD_UNHIDE)
            loadApps(retry = 1)
        }
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(delayedHide)
        handler.postDelayed(delayedHide, HIDE_DELAY_MS)
    }

    private fun selectedApps(): Set<String> {
        return getSharedPreferences(SandboxContract.PREF_SANDBOX_APPS, MODE_PRIVATE)
            .getStringSet(SandboxContract.KEY_SELECTED_APPS, emptySet())
            .orEmpty()
    }

    private fun sendCommand(command: String): Boolean {
        val apps = selectedApps().toList()
        if (apps.isEmpty()) return false

        val target = workProfile() ?: return false
        val sent = CrossProfileBridge.sendToUser(this, target, command, apps)
        if (sent && command == SandboxContract.CMD_UNHIDE) hasUnhidden = true
        if (command == SandboxContract.CMD_HIDE) hasUnhidden = false
        return sent
    }

    private fun loadApps(retry: Int) {
        val packages = selectedApps()
        if (packages.isEmpty()) {
            showEmpty()
            return
        }

        val target = workProfile() ?: Process.myUserHandle()
        val apps = mutableListOf<LauncherActivityInfo>()
        for (pkg in packages) {
            runCatching {
                launcherApps.getActivityList(pkg, target).firstOrNull()?.let { apps.add(it) }
            }
        }

        if (apps.isEmpty()) {
            if (retry > 0) {
                handler.postDelayed({ loadApps(retry - 1) }, 500L)
                return
            }
            showEmpty()
            return
        }

        emptyState.visibility = View.GONE
        rvApps.visibility = View.VISIBLE
        tvAppCount.text = "${apps.size} apps"
        rvApps.adapter = AppAdapter(apps) { launchApp(it) }
    }

    private fun launchApp(info: LauncherActivityInfo) {
        val unhidden = sendCommand(SandboxContract.CMD_UNHIDE)
        if (!unhidden) {
            Toast.makeText(this, "Cannot access work profile app", Toast.LENGTH_SHORT).show()
            return
        }

        runCatching {
            launcherApps.startMainActivity(info.componentName, info.user, null, null)
        }.onFailure {
            Log.e(TAG, "Failed to launch app: ${it.message}")
            Toast.makeText(this, "Failed to launch", Toast.LENGTH_SHORT).show()
        }
    }

    private fun workProfile(): UserHandle? = ProfileUsers.commandTarget(this)

    private fun showEmpty() {
        emptyState.visibility = View.VISIBLE
        rvApps.visibility = View.GONE
        tvAppCount.text = "0 apps"
    }

    private fun openAppPicker() {
        startActivity(Intent(this, AppPickerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY)
        })
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY)
        })
    }

    private fun openPlayStore() {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.recoverCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store")))
        }.onFailure {
            Toast.makeText(this, "Cannot open Play Store", Toast.LENGTH_SHORT).show()
        }
    }

    private fun excludeFromRecents() {
        runCatching {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            am.appTasks.forEach { it.setExcludeFromRecents(true) }
        }
    }
}
