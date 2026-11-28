package com.flow.todo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flow.todo.coach.data.CoachController
import com.flow.todo.domain.model.FlowTab
import com.flow.todo.ui.coach.CoachCard
import com.flow.todo.ui.coach.CoachSettingsSheet
import com.flow.todo.ui.components.FluidIslandNavBar
import com.flow.todo.ui.components.FluidTopBar
import com.flow.todo.ui.screens.CalendarScreen
import com.flow.todo.ui.screens.FluidSettingsSheet
import com.flow.todo.ui.screens.QuickCaptureSheet
import com.flow.todo.ui.screens.TasksScreen
import com.flow.todo.ui.state.FlowViewModel
import com.flow.todo.ui.theme.FluidSprings
import com.flow.todo.ui.theme.FluidTheme
import com.flow.todo.ui.theme.fluidProgressiveBlur

/**
 * Living Flow App Shell:
 * - Instant cold start (no splash overlay)
 * - Full-bleed edge-to-edge layout with static subtle radial top glow (0% idle GPU)
 * - Per-tab LazyListState tracking for progressive blur / morphing TopBar
 * - Floating Island Navigation Bar with progressive bottom blur ramp
 * - Smooth spring-morph AnimatedContent screen transitions
 * - Integrated Quick Capture, Coach & Settings bottom sheets
 */
@Composable
fun FlowAppShell(
    viewModel: FlowViewModel,
    onSignInWithGoogle: () -> Unit = {},
    /** Called when the Quick Capture sheet closes; [saved] is true if a task was added. */
    onQuickCaptureClosed: (saved: Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isReducedMotion = FluidTheme.isReducedMotion
    val colors = FluidTheme.colors
    val context = LocalContext.current

    // AI Coach (bring-your-own-key persona card + widget)
    val coach = remember { CoachController.get(context) }
    var isCoachSettingsOpen by rememberSaveable { mutableStateOf(false) }
    val coachSettingsRequested by coach.settingsRequested.collectAsStateWithLifecycle()
    val coachSettings by coach.settings.collectAsStateWithLifecycle()
    LaunchedEffect(coachSettingsRequested) {
        if (coachSettingsRequested) {
            isCoachSettingsOpen = true
            coach.consumeSettingsRequest()
        }
    }
    // "Every screen open" trigger: fires when the user switches tabs (rate-limited by the coach settings)
    LaunchedEffect(uiState.selectedTab) {
        coach.onScreenOpen()
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.READ_CALENDAR] == true) {
            viewModel.importDeviceCalendars()
        }
    }

    val requestCalendarPermissions: () -> Unit = {
        val hasRead = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        if (hasRead) {
            viewModel.importDeviceCalendars()
        } else {
            calendarPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_CALENDAR,
                    Manifest.permission.WRITE_CALENDAR
                )
            )
        }
    }

    val pickIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importIcsFromUri(uri)
        }
    }

    // Separate scroll states per tab so scroll positions are retained during tab navigation
    val tasksListState = rememberLazyListState()
    val calendarListState = rememberLazyListState()

    val currentListState = when (uiState.selectedTab) {
        FlowTab.TASKS -> tasksListState
        FlowTab.CALENDAR -> calendarListState
    }

    // TopBar elevates and morphs when content scrolls beneath it
    val isScrolled by remember(currentListState) {
        derivedStateOf {
            currentListState.firstVisibleItemIndex > 0 || currentListState.firstVisibleItemScrollOffset > 24
        }
    }

    val (currentTitle, currentSubtitle) = when (uiState.selectedTab) {
        FlowTab.TASKS -> {
            val sections = uiState.taskSections
            val dueNow = sections.overdue.size + sections.today.size
            "Tasks" to when {
                sections.overdue.isNotEmpty() -> "${sections.overdue.size} overdue • ${sections.today.size} due today"
                dueNow > 0 -> "$dueNow due today • ${sections.openCount} open"
                sections.openCount > 0 -> "Nothing due today • ${sections.openCount} open"
                else -> "All clear ✨"
            }
        }
        FlowTab.CALENDAR -> {
            val total = uiState.todayCalendarEvents.size
            val completed = uiState.todayCalendarEvents.count { it.isCompleted }
            "Calendar" to if (total > 0) {
                "$completed of $total events completed today"
            } else {
                "Schedule & Agenda • Check events off as you go"
            }
        }
    }

    // Full-bleed edge-to-edge content padding: items scroll freely beneath the floating bars
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val screenContentPadding = PaddingValues(
        top = topInset + 76.dp,
        bottom = bottomInset + 96.dp
    )

    val topGlowAlpha = if (colors.isDark) 0.11f else 0.07f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgBase)
            .drawBehind {
                // Static subtle radial top glow tinted with active Momentum / Material You accent
                val effectiveRadius = size.width * 0.9f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            colors.accent.copy(alpha = topGlowAlpha),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, 0f),
                        radius = effectiveRadius
                    ),
                    radius = effectiveRadius,
                    center = Offset(size.width * 0.5f, 0f)
                )
            }
    ) {
        // Main Screen Content with Living Flow Spring-Morph Transitions
        AnimatedContent(
            targetState = uiState.selectedTab,
            transitionSpec = {
                if (isReducedMotion) {
                    fadeIn(animationSpec = tween(durationMillis = 150)) togetherWith
                            fadeOut(animationSpec = tween(durationMillis = 150))
                } else {
                    val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(
                        animationSpec = FluidSprings.morph(false)
                    ) { (it * 0.18f).toInt() * direction } + fadeIn(
                        animationSpec = tween(durationMillis = 220)
                    ) + scaleIn(
                        initialScale = 0.92f,
                        animationSpec = FluidSprings.morph(false)
                    )).togetherWith(
                        slideOutHorizontally(
                            animationSpec = FluidSprings.morph(false)
                        ) { (-it * 0.18f).toInt() * direction } + fadeOut(
                            animationSpec = tween(durationMillis = 180)
                        ) + scaleOut(
                            targetScale = 0.92f,
                            animationSpec = FluidSprings.morph(false)
                        )
                    )
                }
            },
            label = "livingFlowTabTransition",
            modifier = Modifier.fillMaxSize()
        ) { tab ->
            when (tab) {
                FlowTab.TASKS -> TasksScreen(
                    sections = uiState.taskSections,
                    completedTodayCount = uiState.completedTodayCount,
                    totalTodayCount = uiState.totalTodayTargetCount,
                    dailyProgress = uiState.dailyProgress,
                    onToggleComplete = viewModel::toggleTaskCompletion,
                    onToggleFlag = viewModel::toggleTaskFlag,
                    onSetDueDate = viewModel::assignTaskDate,
                    onDeleteTask = viewModel::deleteTask,
                    onUpdateText = viewModel::updateTaskText,
                    onToggleSubtask = viewModel::toggleSubtaskCompletion,
                    onAddSubtask = viewModel::addSubtask,
                    onDeleteSubtask = viewModel::deleteSubtask,
                    onQuickAdd = { viewModel.setQuickCaptureOpen(true) },
                    coachCard = if (coachSettings.enabled) {
                        {
                            CoachCard(
                                controller = coach,
                                onOpenSettings = { isCoachSettingsOpen = true }
                            )
                        }
                    } else {
                        null
                    },
                    contentPadding = screenContentPadding,
                    listState = tasksListState
                )

                FlowTab.CALENDAR -> CalendarScreen(
                    calendarEvents = uiState.allCalendarEvents,
                    scheduledTasks = uiState.allTasks,
                    selectedDate = uiState.selectedCalendarDate,
                    dailySummary = uiState.calendarDailySummary,
                    dailyProgress = uiState.dailyProgress,
                    isImporting = uiState.isCalendarImporting,
                    importMessage = uiState.calendarImportMessage,
                    onSelectDate = viewModel::selectCalendarDate,
                    onToggleEventCompletion = viewModel::toggleCalendarEventCompletion,
                    onToggleTaskCompletion = viewModel::toggleTaskCompletion,
                    onImportDeviceCalendars = requestCalendarPermissions,
                    onPickIcsFile = {
                        runCatching {
                            pickIcsLauncher.launch(arrayOf("text/calendar", "*/*"))
                        }
                    },
                    onClearImportMessage = viewModel::clearCalendarImportMessage,
                    contentPadding = screenContentPadding,
                    listState = calendarListState
                )
            }
        }

        // Bottom Progressive Scrim Ramp for Floating Island Bar
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(115.dp)
                .fluidProgressiveBlur(fromTop = false, height = 115.dp)
        )

        // Floating Island Navigation Bar with Quick-Capture Button
        FluidIslandNavBar(
            selectedTab = uiState.selectedTab,
            tasksBadgeCount = uiState.taskSections.overdue.size + uiState.taskSections.today.size,
            onTabSelected = viewModel::selectTab,
            onQuickAddClick = { viewModel.setQuickCaptureOpen(true) },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        // Morphing Glass Top Bar
        FluidTopBar(
            title = currentTitle,
            subtitle = currentSubtitle,
            isScrolled = isScrolled,
            onSettingsClick = { viewModel.setSettingsOpen(true) },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // Quick Capture (smart dates + voice + subtasks)
        if (uiState.isQuickCaptureOpen) {
            var captureSaved by remember { mutableStateOf(false) }
            QuickCaptureSheet(
                initialTitle = uiState.quickCaptureInitialTitle,
                autoStartVoice = uiState.quickCaptureAutoVoice,
                onDismiss = {
                    viewModel.setQuickCaptureOpen(false)
                    onQuickCaptureClosed(captureSaved)
                },
                onSaveTask = { title, notes, dueDateEpochDay, isFlagged, recurrenceRule, subtasks ->
                    captureSaved = true
                    viewModel.addTask(
                        title = title,
                        notes = notes,
                        dueDateEpochDay = dueDateEpochDay,
                        isFlagged = isFlagged,
                        recurrenceRule = recurrenceRule,
                        subtasks = subtasks
                    )
                },
                onBatchAddTasks = { drafts ->
                    captureSaved = true
                    viewModel.addTasksBatch(drafts)
                }
            )
        }

        if (isCoachSettingsOpen) {
            CoachSettingsSheet(
                controller = coach,
                onDismiss = { isCoachSettingsOpen = false }
            )
        }

        // Living Flow Settings, Momentum Spectrum & Cloud Sync Sheet
        if (uiState.isSettingsOpen) {
            FluidSettingsSheet(
                preferences = uiState.accessibility,
                onUpdatePreferences = viewModel::updateAccessibility,
                onDismiss = { viewModel.setSettingsOpen(false) },
                dailyProgress = uiState.dailyProgress,
                cloudSyncState = uiState.cloudSyncState,
                onSignInWithGoogle = onSignInWithGoogle,
                onSignInWithEmail = viewModel::signInWithEmail,
                onSignOutCloud = viewModel::signOutCloud,
                onSyncCloudNow = viewModel::syncWithCloudNow,
                onSaveFirebaseConfig = viewModel::updateFirebaseConfig,
                onOpenCoachSettings = {
                    viewModel.setSettingsOpen(false)
                    isCoachSettingsOpen = true
                }
            )
        }
    }
}
