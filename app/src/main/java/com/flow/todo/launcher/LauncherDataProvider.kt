package com.flow.todo.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.flow.todo.data.local.FlowDatabase
import com.flow.todo.data.local.toDomain
import kotlinx.coroutines.runBlocking

/**
 * Flow's tasks and today's events for launchers, as Omalauncher's `android.app("com.flow.randall")` reads them: its
 * contract is docs/APP_DATA.md in Omalauncher's repository. call("read") answers `ask` until the user allows the
 * calling launcher in Settings → Launchers, and otherwise `ok` with [LauncherSummary]'s JSON, from the Room database
 * on the phone. Flow has no app lock, so it never answers `locked`.
 */
class LauncherDataProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "read") return null
        val context = context ?: return null
        // Android checks the package against the caller's uid.
        val caller = callingPackage ?: return null
        val out = Bundle().apply {
            putInt("contract", CONTRACT)
            putString("allow", ALLOW_LINK)
        }
        val access = LauncherAccess.get(context)
        if (!access.allowed(caller)) {
            access.asked(caller)
            return out.apply { putString("status", "ask") }
        }
        val dao = FlowDatabase.getInstance(context).flowDao()
        val (tasks, events) = runBlocking { dao.getAllTasks().map { it.toDomain() } to dao.getAllCalendarEvents().map { it.toDomain() } }
        return out.apply {
            putString("status", "ok")
            putString("json", LauncherSummary.json(tasks, events).toString())
            lastChange(context).takeIf { it > 0 }?.let { putLong("updated", it) }
        }
    }

    // Answers call() alone: there are no rows to query or change.
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val CONTRACT = 1
        const val ALLOW_LINK = "flow://settings"
        private const val PREFS = "launchers"
        private const val LAST_CHANGE = "lastChange"

        /** Launchers showing the summary read it again: after a task or event changed, or a launcher was allowed. */
        fun changed(context: Context) {
            runCatching { context.contentResolver.notifyChange(Uri.parse("content://${context.packageName}.omalauncher/data"), null) }
        }

        /** Tasks or events changed (Room's invalidation tracker says so): remembered as `updated`, then [changed]. */
        fun dataChanged(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(LAST_CHANGE, System.currentTimeMillis()).apply()
            changed(context)
        }

        private fun lastChange(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_CHANGE, 0L)
    }
}
