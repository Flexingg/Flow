package com.flow.todo.launcher

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A launcher that asked to read Flow's summary: [label] is its name on the phone, or its package when it has none. */
data class LauncherApp(val pkg: String, val label: String, val allowed: Boolean)

/** Where [LauncherAccess] keeps its two package sets. */
interface PackageSets {
    fun get(key: String): Set<String>
    fun put(values: Map<String, Set<String>>)
}

/**
 * Which launchers may read Flow's summary, like Omalauncher's `android.app("com.flow.randall")` widgets. None may
 * until the user allows it in Settings → Launchers; one that tries is remembered as having asked, so it can be listed
 * there by name.
 */
class LauncherAccess(
    private val sets: PackageSets,
    private val label: (String) -> String = { it },
    private val onChange: () -> Unit = {},
) {
    private val _apps = MutableStateFlow(load())

    /** Every launcher that asked or was allowed, with whether it's allowed. */
    val apps: StateFlow<List<LauncherApp>> = _apps.asStateFlow()

    /** Whether [pkg] may read the summary. Called from the provider's binder thread: never blocks for long. */
    fun allowed(pkg: String): Boolean = pkg in sets.get(ALLOWED)

    /** [pkg] asked without being allowed: remembered, to list it. */
    fun asked(pkg: String) {
        synchronized(this) {
            val asked = sets.get(ASKED)
            if (pkg in asked) return
            sets.put(mapOf(ASKED to asked + pkg))
        }
        _apps.value = load()
    }

    fun setAllowed(pkg: String, allowed: Boolean) {
        synchronized(this) {
            val set = sets.get(ALLOWED)
            sets.put(mapOf(ALLOWED to (if (allowed) set + pkg else set - pkg), ASKED to sets.get(ASKED) + pkg))
        }
        _apps.value = load()
        onChange()
    }

    private fun load(): List<LauncherApp> {
        val allowed = sets.get(ALLOWED)
        return (allowed + sets.get(ASKED)).sorted().map { LauncherApp(it, label(it), it in allowed) }
    }

    companion object {
        private const val ALLOWED = "allowed"
        private const val ASKED = "asked"

        @Volatile
        private var instance: LauncherAccess? = null

        /** The app's allow list, in its private storage. */
        fun get(context: Context): LauncherAccess = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val prefs = app.getSharedPreferences("launchers", Context.MODE_PRIVATE)
                val sets = object : PackageSets {
                    override fun get(key: String): Set<String> = prefs.getStringSet(key, emptySet()).orEmpty().toSet()
                    override fun put(values: Map<String, Set<String>>) {
                        prefs.edit().apply { values.forEach { (k, v) -> putStringSet(k, v) } }.apply()
                    }
                }
                LauncherAccess(sets, label = { appLabel(app, it) }, onChange = { LauncherDataProvider.changed(app) })
                    .also { instance = it }
            }
        }

        /** A launcher that used the provider is visible to this app, so its name can be shown. */
        private fun appLabel(context: Context, pkg: String): String = try {
            context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() }
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }
}
