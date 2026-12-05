package com.github.gezimos.inkos.pocket

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Pocket OS dock: four fixed shortcuts that launch the device's existing apps.
 *
 * No package names are hardcoded. A slot is resolved, in order, from:
 *  1. the app the user assigned (long-press a dock item),
 *  2. an installed launchable app whose visible label matches the slot's hints,
 *  3. otherwise the user is asked to pick an app.
 * The Settings slot defaults to the device's own launchable Settings app (as the stock launcher opens it).
 */
object PocketDock {

    enum class Slot(val label: String, val labelHints: List<String>) {
        READER("Reader", listOf("koreader", "books", "reader")),
        TRANSFER("Transfer", listOf("file transfer", "wireless transfer", "transfer")),
        FILES("Files", listOf("file manager", "files", "file explorer")),
        SETTINGS("Settings", emptyList())
    }

    data class LaunchableApp(val label: String, val component: ComponentName)

    private const val PREFS = "pocketos_dock"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun launchableApps(ctx: Context): List<LaunchableApp> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            .map {
                LaunchableApp(
                    label = it.loadLabel(pm).toString(),
                    component = ComponentName(it.activityInfo.packageName, it.activityInfo.name)
                )
            }
            .distinctBy { it.component }
            .sortedBy { it.label.lowercase() }
    }

    fun assigned(ctx: Context, slot: Slot): ComponentName? =
        prefs(ctx).getString(slot.name, null)?.let { ComponentName.unflattenFromString(it) }

    fun assign(ctx: Context, slot: Slot, component: ComponentName?) {
        prefs(ctx).edit().apply {
            if (component == null) remove(slot.name) else putString(slot.name, component.flattenToString())
        }.apply()
    }

    /** Label-based match among installed apps. Exact label first, then "contains", in hint order. */
    fun autoDetect(ctx: Context, slot: Slot): LaunchableApp? {
        if (slot.labelHints.isEmpty()) return null
        val apps = launchableApps(ctx)
        for (hint in slot.labelHints) {
            apps.firstOrNull { it.label.trim().lowercase() == hint }?.let { return it }
        }
        for (hint in slot.labelHints) {
            apps.firstOrNull { it.label.lowercase().contains(hint) }?.let { return it }
        }
        return null
    }

    fun labelFor(ctx: Context, component: ComponentName): String? = try {
        val pm = ctx.packageManager
        pm.getActivityInfo(component, 0).loadLabel(pm).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    sealed class LaunchResult {
        object Launched : LaunchResult()
        data class AutoAssigned(val label: String) : LaunchResult()
        object NeedsChoice : LaunchResult()
    }

    fun launch(ctx: Context, slot: Slot): LaunchResult {
        assigned(ctx, slot)?.let { comp ->
            if (start(ctx, comp)) return LaunchResult.Launched
            assign(ctx, slot, null) // stale assignment (app removed)
        }
        if (slot == Slot.SETTINGS) {
            // Open the device's own Settings app through its launcher entry, exactly as the stock
            // XTEINK launcher does. The generic ACTION_SETTINGS intent can resolve to a different
            // (AOSP) settings screen that looks unlike the native one.
            nativeSettings(ctx)?.let { if (start(ctx, it.component)) return LaunchResult.Launched }
            return try {
                ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LaunchResult.Launched
            } catch (_: ActivityNotFoundException) {
                LaunchResult.NeedsChoice
            }
        }
        val found = autoDetect(ctx, slot) ?: return LaunchResult.NeedsChoice
        assign(ctx, slot, found.component)
        return if (start(ctx, found.component)) LaunchResult.AutoAssigned(found.label) else LaunchResult.NeedsChoice
    }

    /** The launchable app labelled "Settings"; an OEM one is preferred over AOSP's. */
    fun nativeSettings(ctx: Context): LaunchableApp? {
        val apps = launchableApps(ctx).filter { it.label.trim().equals("settings", true) || it.label.trim().equals("setting", true) }
        return apps.firstOrNull { it.component.packageName != "com.android.settings" } ?: apps.firstOrNull()
    }

    fun start(ctx: Context, component: ComponentName): Boolean = try {
        if (component.packageName == "com.android.settings" || component == nativeSettings(ctx)?.component) {
            com.github.gezimos.inkos.pocket.system.SystemGuard.grantPass(ctx)
        }
        ctx.startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        )
        true
    } catch (_: Exception) {
        false
    }
}
