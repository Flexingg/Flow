package com.flow.todo

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flow.todo.coach.data.CoachController
import com.flow.todo.data.calendar.CalendarImportManager
import com.flow.todo.data.cloud.FirestoreSyncManager
import com.flow.todo.data.local.FlowDatabase
import com.flow.todo.data.repository.FlowRepository
import com.flow.todo.domain.model.FlowTab
import com.flow.todo.ui.FlowAppShell
import com.flow.todo.ui.state.FlowViewModel
import com.flow.todo.ui.theme.FluidTheme
import com.flow.todo.widget.FlowCalendarWidgetProvider
import com.flow.todo.widget.FlowCoachWidgetProvider
import com.flow.todo.widget.FlowGlassWidgetProvider

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: FlowViewModel
    private lateinit var firestoreSyncManager: FirestoreSyncManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val database = FlowDatabase.getInstance(applicationContext)
        val repository = FlowRepository(database.flowDao(), applicationContext)
        firestoreSyncManager = FirestoreSyncManager(applicationContext, repository)
        val calendarImportManager = CalendarImportManager(applicationContext, repository)

        viewModel = ViewModelProvider(
            this,
            FlowViewModel.provideFactory(
                repository = repository,
                firestoreSyncManager = firestoreSyncManager,
                appContext = applicationContext,
                calendarImportManager = calendarImportManager
            )
        )[FlowViewModel::class.java]

        if (savedInstanceState == null) handleIncomingIntent(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            val googleSignInLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                viewModel.onGoogleSignInResult(result.data)
            }

            val requestGoogleSignIn: () -> Unit = {
                runCatching {
                    viewModel.getGoogleSignInIntent()?.let { signInIntent ->
                        googleSignInLauncher.launch(signInIntent)
                    }
                }
            }

            FluidTheme(
                preferences = uiState.accessibility,
                dailyProgress = uiState.dailyProgress
            ) {
                FlowAppShell(
                    viewModel = viewModel,
                    onSignInWithGoogle = requestGoogleSignIn,
                    onQuickCaptureClosed = ::onQuickCaptureClosed
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    /**
     * When Quick Capture was opened from outside the app (widget "+", Quick Settings tile, launcher
     * shortcut, share sheet, Assistant), closing it sends the user straight back to where they were
     * instead of leaving them inside Flow. The task stays warm in the background for the next capture.
     */
    private var captureLaunchedExternally = false

    private fun onQuickCaptureClosed(saved: Boolean) {
        if (!captureLaunchedExternally) return
        captureLaunchedExternally = false
        if (saved) Toast.makeText(this, "Task captured", Toast.LENGTH_SHORT).show()
        moveTaskToBack(true)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null || !::viewModel.isInitialized) return
        captureLaunchedExternally = intent.action in CAPTURE_ACTIONS
        when (intent.action) {
            FlowGlassWidgetProvider.ACTION_QUICK_CAPTURE -> {
                val draft = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                viewModel.openQuickCaptureWithDraft(initialTitle = draft, autoStartVoice = false)
            }
            FlowGlassWidgetProvider.ACTION_VOICE_CAPTURE -> {
                viewModel.openQuickCaptureWithDraft(initialTitle = "", autoStartVoice = true)
            }
            FlowCalendarWidgetProvider.ACTION_OPEN_CALENDAR -> {
                viewModel.selectTab(FlowTab.CALENDAR)
            }
            FlowGlassWidgetProvider.ACTION_OPEN_TODAY -> {
                viewModel.selectTab(FlowTab.TASKS)
            }
            ACTION_OPEN_SETTINGS -> {
                viewModel.setSettingsOpen(true)
            }
            FlowCoachWidgetProvider.ACTION_OPEN_COACH -> {
                viewModel.selectTab(FlowTab.TASKS)
                val coach = CoachController.get(applicationContext)
                val s = coach.settings.value
                if (!s.enabled || s.provider !in coach.configuredProviders.value) coach.requestSettings()
            }
            "com.google.android.gms.actions.CREATE_NOTE",
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
                    ?: ""
                viewModel.openQuickCaptureWithDraft(
                    initialTitle = text.trim(),
                    autoStartVoice = false
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Fast no-op when coach is disabled; respects min gap / quiet hours / daily cap when enabled.
        CoachController.get(applicationContext).onAppOpen()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::firestoreSyncManager.isInitialized) {
            firestoreSyncManager.destroy()
        }
    }

    companion object {
        /** Opens Settings (`flow://settings`), where launchers are allowed to read Flow's summary. */
        const val ACTION_OPEN_SETTINGS = "com.flow.todo.ACTION_OPEN_SETTINGS"

        private val CAPTURE_ACTIONS = setOf(
            FlowGlassWidgetProvider.ACTION_QUICK_CAPTURE,
            FlowGlassWidgetProvider.ACTION_VOICE_CAPTURE,
            "com.google.android.gms.actions.CREATE_NOTE",
            Intent.ACTION_SEND
        )
    }
}
