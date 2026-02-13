package com.workprofile.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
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

class AppPickerActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "AppPickerActivity"
    }

    data class PickerApp(
        val name: String,
        val packageName: String,
        val icon: Drawable,
        val isInstalledInWork: Boolean,
        var isSelected: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_picker)
        excludeFromRecents()

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        val recyclerView: RecyclerView = findViewById(R.id.rvPickerApps)
        recyclerView.layoutManager = LinearLayoutManager(this)

        val saved = getSavedApps()
        val apps = loadApps(saved)
        recyclerView.adapter = PickerAdapter(apps) { app, added ->
            onToggleApp(app, added)
        }
    }

    private fun onToggleApp(app: PickerApp, added: Boolean) {
        val current = getSavedApps().toMutableSet()
        if (added) current.add(app.packageName) else current.remove(app.packageName)
        saveApps(current)

        val singleCommand = when {
            added && app.isInstalledInWork -> SandboxContract.CMD_UNHIDE
            added -> SandboxContract.CMD_INSTALL
            else -> SandboxContract.CMD_HIDE
        }

        sendCommand(singleCommand, listOf(app.packageName))
        sendCommand(SandboxContract.CMD_SYNC_APPS, current.toList())

        val message = when {
            added && app.isInstalledInWork -> "Added to sandbox"
            added -> "Cloning to work profile"
            else -> "Removed from sandbox"
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun sendCommand(command: String, apps: List<String>) {
        val target = ProfileUsers.commandTarget(this)
        if (target == null) {
            Log.w(TAG, "No work profile target for command $command")
            return
        }
        CrossProfileBridge.sendToUser(this, target, command, apps)
    }

    private fun loadApps(savedApps: Set<String>): List<PickerApp> {
        val pm = packageManager
        val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val workUser = ProfileUsers.commandTarget(this)

        val workPackages = mutableSetOf<String>()
        if (workUser != null) {
            runCatching {
                launcherApps.getActivityList(null, workUser)
                    .mapTo(workPackages) { it.componentName.packageName }
            }.onFailure {
                Log.w(TAG, "Failed reading work apps: ${it.message}")
            }
        }

        val personalApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { app ->
                val isUserApp = (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0
                val isSelf = app.packageName == packageName
                val isLaunchable = pm.getLaunchIntentForPackage(app.packageName) != null
                isUserApp && !isSelf && isLaunchable
            }

        val display = mutableListOf<PickerApp>()
        val seen = mutableSetOf<String>()

        for (app in personalApps) {
            val pkg = app.packageName
            seen.add(pkg)
            display += PickerApp(
                name = pm.getApplicationLabel(app).toString(),
                packageName = pkg,
                icon = pm.getApplicationIcon(app),
                isInstalledInWork = pkg in workPackages,
                isSelected = pkg in savedApps
            )
        }

        if (workUser != null) {
            runCatching {
                launcherApps.getActivityList(null, workUser)
                    .filter { it.componentName.packageName !in seen }
                    .filter { it.componentName.packageName != packageName }
                    .forEach { info ->
                        display += PickerApp(
                            name = info.label.toString(),
                            packageName = info.componentName.packageName,
                            icon = info.getIcon(0),
                            isInstalledInWork = true,
                            isSelected = info.componentName.packageName in savedApps
                        )
                    }
            }
        }

        return display.sortedWith(
            compareByDescending<PickerApp> { it.isSelected }
                .thenByDescending { it.isInstalledInWork }
                .thenBy { it.name.lowercase() }
        )
    }

    private fun getSavedApps(): Set<String> {
        return getSharedPreferences(SandboxContract.PREF_SANDBOX_APPS, Context.MODE_PRIVATE)
            .getStringSet(SandboxContract.KEY_SELECTED_APPS, emptySet())
            .orEmpty()
    }

    private fun saveApps(apps: Set<String>) {
        getSharedPreferences(SandboxContract.PREF_SANDBOX_APPS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(SandboxContract.KEY_SELECTED_APPS, apps)
            .apply()
    }

    private fun excludeFromRecents() {
        runCatching {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            am.appTasks.forEach { it.setExcludeFromRecents(true) }
        }
    }

    private inner class PickerAdapter(
        private val apps: List<PickerApp>,
        private val onToggle: (PickerApp, Boolean) -> Unit
    ) : RecyclerView.Adapter<PickerAdapter.VH>() {

        inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val icon: ImageView = itemView.findViewById(R.id.ivPickerIcon)
            val name: TextView = itemView.findViewById(R.id.tvPickerAppName)
            val status: TextView = itemView.findViewById(R.id.tvPickerPkgName)
            val action: ImageView = itemView.findViewById(R.id.ivPickerAction)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_app_picker, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val app = apps[position]
            holder.icon.setImageDrawable(app.icon)
            holder.name.text = app.name
            holder.status.text = if (app.isInstalledInWork) "Installed in sandbox" else "Not installed in sandbox"

            if (app.isSelected) {
                holder.action.setImageResource(android.R.drawable.checkbox_on_background)
                holder.itemView.alpha = 1f
            } else {
                holder.action.setImageResource(android.R.drawable.ic_input_add)
                holder.itemView.alpha = 0.85f
            }

            holder.itemView.setOnClickListener {
                app.isSelected = !app.isSelected
                notifyItemChanged(position)
                onToggle(app, app.isSelected)
            }
        }

        override fun getItemCount(): Int = apps.size
    }
}
