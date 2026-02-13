package com.workprofile.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * AppPickerActivity - Shows installable Personal apps AND existing Work Profile apps.
 */
class AppPickerActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "AppPickerActivity"
        private const val PREF_NAME = "sandbox_apps"
        private const val KEY_APPS = "selected_apps"
    }

    data class PickerApp(
        val name: String,
        val packageName: String,
        val icon: Drawable,
        var isSelected: Boolean,
        val isInstalledInWork: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_picker)

        excludeFromRecents()

        val btnBack: ImageButton = findViewById(R.id.btnBack)
        val rvPickerApps: RecyclerView = findViewById(R.id.rvPickerApps)

        btnBack.setOnClickListener { finish() }

        rvPickerApps.layoutManager = LinearLayoutManager(this)

        val savedApps = getSavedApps()
        val apps = getAllApps(savedApps)

        Log.d(TAG, "Found ${apps.size} apps total")

        rvPickerApps.adapter = PickerAdapter(apps) { app, added ->
            toggleApp(app, added)
            if (added) {
                val msg = if (app.isInstalledInWork) "Added to Sandbox view" else "Cloning to Sandbox..."
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Removed from Sandbox view", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun excludeFromRecents() {
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            for (task in am.appTasks) {
                task.setExcludeFromRecents(true)
            }
        } catch (_: Exception) {}
    }

    private fun getAllApps(savedApps: Set<String>): List<PickerApp> {
        val pm = packageManager
        val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val um = getSystemService(Context.USER_SERVICE) as android.os.UserManager
        
        val workUser = um.userProfiles.firstOrNull { it != Process.myUserHandle() }
        val workAppsMap = mutableMapOf<String, Boolean>() // Package -> true

        // 1. Get apps already installed in Work Profile
        if (workUser != null) {
            try {
                launcherApps.getActivityList(null, workUser).forEach { 
                    workAppsMap[it.componentName.packageName] = true 
                }
            } catch (e: Exception) { Log.e(TAG, "Failed to get work apps: ${e.message}") }
        }

        // 2. Get apps from Personal Profile (installable)
        val personalApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { app ->
                val isUser = (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0
                val isSelf = app.packageName == packageName
                val isLaunchable = pm.getLaunchIntentForPackage(app.packageName) != null
                !isSelf && isLaunchable && isUser
            }

        // 3. Merge
        // detailed list
        val displayList = ArrayList<PickerApp>()
        val seenPackages = HashSet<String>()

        // Add Personal apps (marking if they are also in work)
        for (app in personalApps) {
            val pkg = app.packageName
            seenPackages.add(pkg)
            val inWork = workAppsMap.containsKey(pkg)
            
            displayList.add(PickerApp(
                name = pm.getApplicationLabel(app).toString(),
                packageName = pkg,
                icon = pm.getApplicationIcon(app),
                isSelected = pkg in savedApps,
                isInstalledInWork = inWork
            ))
        }

        // Add Work-only apps (e.g. downloaded from Work Play Store)
        if (workUser != null) {
            try {
                val workOnlyApps = launcherApps.getActivityList(null, workUser)
                    .filter { !seenPackages.contains(it.componentName.packageName) }
                    .filter { it.componentName.packageName != packageName } // Don't list self

                for (wa in workOnlyApps) {
                    val pkg = wa.componentName.packageName
                    displayList.add(PickerApp(
                        name = wa.label.toString(),
                        packageName = pkg,
                        icon = wa.getIcon(0), // Load icon from launcher info
                        isSelected = pkg in savedApps,
                        isInstalledInWork = true
                    ))
                }
            } catch (_: Exception) {}
        }

        return displayList.sortedWith(compareByDescending<PickerApp> { it.isSelected }
            .thenByDescending { it.isInstalledInWork }
            .thenBy { it.name.lowercase() })
    }

    // ==================== Persistence ====================

    private fun getSavedApps(): Set<String> {
        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_APPS, emptySet()) ?: emptySet()
    }

    private fun toggleApp(app: PickerApp, add: Boolean) {
        val packageName = app.packageName
        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_APPS, emptySet())?.toMutableSet() ?: mutableSetOf()
        
        if (add) {
            current.add(packageName)
            // If it's already in work, we just need to ensure it's unhidden/enabled
            // If it's NOT in work, we need to install/clone it
            val cmd = if (app.isInstalledInWork) "unhide" else "install"
            sendWorkProfileCmd(cmd, packageName)
        } else {
            current.remove(packageName)
            // If removed from sandbox, hide it (but don't uninstall)
            sendWorkProfileCmd("hide", packageName)
        }
        prefs.edit().putStringSet(KEY_APPS, current).apply()
        
        syncAppListToWorkProfile(current)
    }

    private fun syncAppListToWorkProfile(appList: Set<String>) {
        try {
            val um = getSystemService(Context.USER_SERVICE) as android.os.UserManager
            val self = android.os.Process.myUserHandle()
            val other = um.userProfiles.find { it != self } ?: return
            
            val intent = Intent(MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND).apply {
                setClass(this@AppPickerActivity, ProfileControlActivity::class.java)
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(ProfileControlActivity.EXTRA_COMMAND, ProfileControlActivity.CMD_SYNC_APPS)
                putStringArrayListExtra(ProfileControlActivity.EXTRA_APP_LIST, ArrayList(appList))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            IntentHelper.startActivityAsUser(this, intent, other)
        } catch (e: Exception) { Log.e(TAG, "Sync failed: ${e.message}") }
    }

    private fun sendWorkProfileCmd(cmd: String, pkg: String) {
        try {
            val um = getSystemService(Context.USER_SERVICE) as android.os.UserManager
            val self = android.os.Process.myUserHandle()
            val other = um.userProfiles.find { it != self } ?: return
            
            val intent = Intent(MyDeviceAdminReceiver.ACTION_SANDBOX_COMMAND).apply {
                setClass(this@AppPickerActivity, ProfileControlActivity::class.java)
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(ProfileControlActivity.EXTRA_COMMAND, cmd)
                putStringArrayListExtra(ProfileControlActivity.EXTRA_APP_LIST, arrayListOf(pkg))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            IntentHelper.startActivityAsUser(this, intent, other)
        } catch (e: Exception) { Log.e(TAG, "Failed to send $cmd: ${e.message}") }
    }

    // ==================== Adapter ====================

    inner class PickerAdapter(
        private val apps: List<PickerApp>,
        private val onToggle: (PickerApp, Boolean) -> Unit
    ) : RecyclerView.Adapter<PickerAdapter.VH>() {

        inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val ivIcon: ImageView = itemView.findViewById(R.id.ivPickerIcon)
            val tvName: TextView = itemView.findViewById(R.id.tvPickerAppName)
            val tvPkg: TextView = itemView.findViewById(R.id.tvPickerPkgName)
            val ivAction: ImageView = itemView.findViewById(R.id.ivPickerAction)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_app_picker, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val app = apps[position]
            holder.ivIcon.setImageDrawable(app.icon)
            holder.tvName.text = app.name
            
            // Show status in subtitle
            val status = if (app.isInstalledInWork) "Installed in Sandbox" else "Click to Clone"
            holder.tvPkg.text = status

            if (app.isSelected) {
                holder.ivAction.setImageResource(android.R.drawable.checkbox_on_background)
                holder.itemView.alpha = 1.0f
            } else {
                holder.ivAction.setImageResource(android.R.drawable.ic_input_add)
                // If not selected but installed, opaque. If needs clone, maybe slightly different?
                // For now, keep uniform.
                holder.itemView.alpha = 0.8f
            }

            holder.itemView.setOnClickListener {
                app.isSelected = !app.isSelected
                val added = app.isSelected
                notifyItemChanged(position)
                onToggle(app, added)
            }
        }

        override fun getItemCount(): Int = apps.size
    }
}
