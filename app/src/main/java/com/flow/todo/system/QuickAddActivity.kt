package com.flow.todo.system

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.flow.todo.MainActivity
import com.flow.todo.data.cloud.FirestoreSyncManager
import com.flow.todo.data.local.FlowDatabase
import com.flow.todo.data.repository.FlowRepository
import com.flow.todo.widget.FlowCalendarWidgetProvider
import com.flow.todo.widget.FlowGlassWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Translucent, zero-flash entry point for `flow://` deep links and `com.flow.todo.ACTION_ADD_TASK`
 * intents (for example from Omalauncher omni search, shortcuts, or automation tools).
 *
 * Instant-add requests save the task directly to Room, refresh home-screen widgets, best-effort
 * push to Firestore, show a confirmation Toast, and finish immediately without flashing the app UI.
 * Interactive routes (`flow://capture`, `flow://voice`, `flow://today`, `flow://calendar`, `flow://settings`, or an
 * empty `flow://add`) forward cleanly to [MainActivity].
 */
class QuickAddActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        val command = when {
            intent.action == FlowDeepLink.ACTION_ADD_TASK -> resolveActionAddTask(intent)
            intent.data?.scheme.equals(FlowDeepLink.SCHEME, ignoreCase = true) -> {
                val uri = intent.data!!
                val params = buildMap<String, String?> {
                    uri.queryParameterNames.forEach { key ->
                        put(key, uri.getQueryParameter(key))
                    }
                }
                FlowDeepLink.resolveUri(
                    host = uri.host,
                    path = uri.path,
                    queryParams = params
                )
            }
            else -> null
        } ?: return

        when (command) {
            is FlowDeepLinkCommand.InstantAdd -> {
                val appCtx = applicationContext
                val toastText = FlowDeepLink.formatConfirmationToast(command.task, command.dueDateLabel)
                Toast.makeText(appCtx, toastText, Toast.LENGTH_SHORT).show()

                backgroundScope.launch {
                    val db = FlowDatabase.getInstance(appCtx)
                    val repo = FlowRepository(db.flowDao(), appCtx)
                    repo.upsertTask(command.task)
                    FlowGlassWidgetProvider.requestWidgetUpdate(appCtx)
                    FlowCalendarWidgetProvider.requestUpdate(appCtx)

                    val sync = FirestoreSyncManager(appCtx, repo, attachListeners = false)
                    try {
                        sync.pushTaskNow(command.task)
                    } finally {
                        sync.destroy()
                    }
                }
            }

            is FlowDeepLinkCommand.OpenQuickCapture -> {
                val targetAction = if (command.autoStartVoice) {
                    FlowGlassWidgetProvider.ACTION_VOICE_CAPTURE
                } else {
                    FlowGlassWidgetProvider.ACTION_QUICK_CAPTURE
                }
                forwardToMain(targetAction) {
                    if (command.initialTitle.isNotBlank()) {
                        putExtra(Intent.EXTRA_TEXT, command.initialTitle)
                    }
                }
            }

            FlowDeepLinkCommand.OpenToday -> forwardToMain(FlowGlassWidgetProvider.ACTION_OPEN_TODAY)
            FlowDeepLinkCommand.OpenCalendar -> forwardToMain(FlowCalendarWidgetProvider.ACTION_OPEN_CALENDAR)
            FlowDeepLinkCommand.OpenSettings -> forwardToMain(MainActivity.ACTION_OPEN_SETTINGS)
        }
    }

    private fun resolveActionAddTask(intent: Intent): FlowDeepLinkCommand {
        val rawTitle = intent.getStringExtra(FlowDeepLink.EXTRA_TITLE)
            ?: intent.getStringExtra(FlowDeepLink.EXTRA_TEXT)
            ?: intent.getStringExtra(FlowDeepLink.EXTRA_QUERY)
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: ""
        val rawNotes = intent.getStringExtra(FlowDeepLink.EXTRA_NOTES) ?: ""
        val rawDue = intent.getStringExtra(FlowDeepLink.EXTRA_DUE)
        val rawFlag = if (intent.hasExtra(FlowDeepLink.EXTRA_FLAG)) {
            intent.getBooleanExtra(FlowDeepLink.EXTRA_FLAG, false) ||
                FlowDeepLink.parseBooleanParam(intent.getStringExtra(FlowDeepLink.EXTRA_FLAG)) == true
        } else {
            null
        }
        val instant = if (intent.hasExtra(FlowDeepLink.EXTRA_INSTANT)) {
            intent.getBooleanExtra(FlowDeepLink.EXTRA_INSTANT, true) &&
                FlowDeepLink.parseBooleanParam(intent.getStringExtra(FlowDeepLink.EXTRA_INSTANT)) != false
        } else {
            true
        }

        if (!instant || rawTitle.isBlank()) {
            return FlowDeepLinkCommand.OpenQuickCapture(
                initialTitle = rawTitle.trim(),
                autoStartVoice = false
            )
        }
        val built = FlowDeepLink.buildTaskFromInput(
            rawTitle = rawTitle,
            rawNotes = rawNotes,
            rawDue = rawDue,
            rawFlag = rawFlag
        )
        return if (built != null) {
            FlowDeepLinkCommand.InstantAdd(built.first, built.second)
        } else {
            FlowDeepLinkCommand.OpenQuickCapture()
        }
    }

    private fun forwardToMain(action: String, extras: Intent.() -> Unit = {}) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            this.action = action
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            extras()
        }
        startActivity(mainIntent)
    }

    private companion object {
        val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
