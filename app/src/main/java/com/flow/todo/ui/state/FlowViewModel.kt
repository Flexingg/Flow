package com.flow.todo.ui.state

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.flow.todo.data.calendar.CalendarImportManager
import com.flow.todo.data.cloud.FirestoreSyncManager
import com.flow.todo.data.repository.FlowRepository
import com.flow.todo.domain.model.AccessibilityPreferences
import com.flow.todo.domain.model.CalendarDailySummary
import com.flow.todo.domain.model.CalendarEventItem
import com.flow.todo.domain.model.CloudSyncState
import com.flow.todo.domain.model.FirebaseCloudConfig
import com.flow.todo.domain.model.FlowTab
import com.flow.todo.domain.model.ParsedTaskDraft
import com.flow.todo.domain.model.RecurrenceRule
import com.flow.todo.domain.model.SubtaskItem
import com.flow.todo.domain.model.TaskItem
import com.flow.todo.domain.tasks.TaskSections
import com.flow.todo.widget.FlowCalendarWidgetProvider
import com.flow.todo.widget.FlowGlassWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class FlowUiState(
    val selectedTab: FlowTab = FlowTab.TASKS,
    val allTasks: List<TaskItem> = emptyList(),
    /** The Tasks screen: overdue / today / upcoming / no date / done today. */
    val taskSections: TaskSections = TaskSections(),
    val completedTodayCount: Int = 0,
    val totalTodayTargetCount: Int = 0,
    val dailyProgress: Float = 0f,
    val isQuickCaptureOpen: Boolean = false,
    val quickCaptureInitialTitle: String = "",
    val quickCaptureAutoVoice: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val accessibility: AccessibilityPreferences = AccessibilityPreferences(),
    val cloudSyncState: CloudSyncState = CloudSyncState(),
    val allCalendarEvents: List<CalendarEventItem> = emptyList(),
    val todayCalendarEvents: List<CalendarEventItem> = emptyList(),
    val selectedCalendarDate: LocalDate = LocalDate.now(),
    val calendarDailySummary: CalendarDailySummary = CalendarDailySummary(epochDay = LocalDate.now().toEpochDay()),
    val isCalendarImporting: Boolean = false,
    val calendarImportMessage: String? = null
)

class FlowViewModel(
    private val repository: FlowRepository,
    private val firestoreSyncManager: FirestoreSyncManager? = null,
    private val appContext: Context? = null,
    private val calendarImportManager: CalendarImportManager? = null
) : ViewModel() {

    private data class LocalUiFlags(
        val selectedTab: FlowTab = FlowTab.TASKS,
        val isQuickCaptureOpen: Boolean = false,
        val quickCaptureInitialTitle: String = "",
        val quickCaptureAutoVoice: Boolean = false,
        val isSettingsOpen: Boolean = false,
        val selectedCalendarDate: LocalDate = LocalDate.now(),
        val isCalendarImporting: Boolean = false,
        val calendarImportMessage: String? = null
    )

    private val _localFlags = MutableStateFlow(LocalUiFlags())

    private val cloudSyncFlow: Flow<CloudSyncState> =
        firestoreSyncManager?.state ?: MutableStateFlow(CloudSyncState())

    val uiState: StateFlow<FlowUiState> = combine(
        _localFlags,
        repository.observeTasks(),
        repository.observeCalendarEvents(),
        repository.accessibilityPreferences,
        cloudSyncFlow
    ) { flags, tasks, calendarEvents, accessibility, cloudSync ->
        val today = LocalDate.now()
        val todayEpochDay = today.toEpochDay()

        val taskSections = TaskSections.build(tasks, today)
        val completedTodayCount = taskSections.doneToday.size
        val totalTodayTargetCount = taskSections.overdue.size + taskSections.today.size + completedTodayCount

        val zone = ZoneId.systemDefault()
        val startOfTodayMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val endOfTodayMillis = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L

        val todayCalendarEvents = calendarEvents.filter {
            it.startEpochMillis <= endOfTodayMillis && it.endEpochMillis >= startOfTodayMillis
        }
        val completedTodayCalendarCount = todayCalendarEvents.count { it.isCompleted }

        val calendarDailySummary = CalendarDailySummary(
            epochDay = todayEpochDay,
            totalEventsCount = todayCalendarEvents.size,
            completedEventsCount = completedTodayCalendarCount,
            momentumContribution = if (todayCalendarEvents.isNotEmpty()) {
                completedTodayCalendarCount.toFloat() / todayCalendarEvents.size.toFloat()
            } else {
                0f
            }
        )

        val totalTodayItems = totalTodayTargetCount + todayCalendarEvents.size
        val dailyProgress = if (totalTodayItems == 0) {
            0f
        } else {
            ((completedTodayCount + completedTodayCalendarCount).toFloat() / totalTodayItems.toFloat())
                .coerceIn(0f, 1f)
        }

        FlowUiState(
            selectedTab = flags.selectedTab,
            allTasks = tasks,
            taskSections = taskSections,
            completedTodayCount = completedTodayCount,
            totalTodayTargetCount = totalTodayTargetCount,
            dailyProgress = dailyProgress,
            isQuickCaptureOpen = flags.isQuickCaptureOpen,
            quickCaptureInitialTitle = flags.quickCaptureInitialTitle,
            quickCaptureAutoVoice = flags.quickCaptureAutoVoice,
            isSettingsOpen = flags.isSettingsOpen,
            accessibility = accessibility,
            cloudSyncState = cloudSync,
            allCalendarEvents = calendarEvents,
            todayCalendarEvents = todayCalendarEvents,
            selectedCalendarDate = flags.selectedCalendarDate,
            calendarDailySummary = calendarDailySummary,
            isCalendarImporting = flags.isCalendarImporting,
            calendarImportMessage = flags.calendarImportMessage
        )
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = FlowUiState()
        )

    private fun notifyWidgets() {
        appContext?.let { ctx ->
            FlowGlassWidgetProvider.requestWidgetUpdate(ctx)
            FlowCalendarWidgetProvider.requestUpdate(ctx)
        }
    }

    fun selectTab(tab: FlowTab) {
        _localFlags.update { it.copy(selectedTab = tab) }
    }

    fun setQuickCaptureOpen(open: Boolean) {
        _localFlags.update {
            if (open) {
                it.copy(isQuickCaptureOpen = true)
            } else {
                it.copy(
                    isQuickCaptureOpen = false,
                    quickCaptureInitialTitle = "",
                    quickCaptureAutoVoice = false
                )
            }
        }
    }

    fun openQuickCaptureWithDraft(initialTitle: String = "", autoStartVoice: Boolean = false) {
        _localFlags.update {
            it.copy(
                isQuickCaptureOpen = true,
                quickCaptureInitialTitle = initialTitle,
                quickCaptureAutoVoice = autoStartVoice
            )
        }
    }

    fun setSettingsOpen(open: Boolean) {
        _localFlags.update { it.copy(isSettingsOpen = open) }
    }

    fun addTask(
        title: String,
        notes: String = "",
        dueDateEpochDay: Long? = null,
        isFlagged: Boolean = false,
        recurrenceRule: RecurrenceRule? = null,
        subtasks: List<SubtaskItem> = emptyList()
    ) {
        if (title.isBlank()) return
        val hasRecurrence = recurrenceRule != null && recurrenceRule.isRecurring
        val effectiveDueDate = when {
            dueDateEpochDay != null -> dueDateEpochDay
            hasRecurrence -> recurrenceRule!!.firstMatchingOrAfter(LocalDate.now()).toEpochDay()
            else -> null
        }
        val newTask = TaskItem(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            notes = notes.trim(),
            dueDateEpochDay = effectiveDueDate,
            isFlagged = isFlagged,
            isCompleted = false,
            recurrenceRule = if (hasRecurrence) recurrenceRule else null,
            subtasks = subtasks,
            createdAt = System.currentTimeMillis(),
            completedAt = null
        )
        viewModelScope.launch {
            repository.upsertTask(newTask)
            firestoreSyncManager?.pushTask(newTask)
            notifyWidgets()
        }
    }

    fun addTasksBatch(drafts: List<ParsedTaskDraft>) {
        if (drafts.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val today = LocalDate.now()
            val tasks = drafts.map { draft ->
                val hasRecurrence = draft.recurrenceRule != null && draft.recurrenceRule.isRecurring
                val effectiveDueDate = when {
                    draft.dueDateEpochDay != null -> draft.dueDateEpochDay
                    hasRecurrence -> draft.recurrenceRule!!.firstMatchingOrAfter(today).toEpochDay()
                    else -> null
                }
                TaskItem(
                    id = UUID.randomUUID().toString(),
                    title = draft.title.trim(),
                    notes = draft.notes.trim(),
                    dueDateEpochDay = effectiveDueDate,
                    isFlagged = draft.isFlagged,
                    isCompleted = false,
                    recurrenceRule = if (hasRecurrence) draft.recurrenceRule else null,
                    createdAt = now
                )
            }
            repository.upsertTasks(tasks)
            tasks.forEach { firestoreSyncManager?.pushTask(it) }
            notifyWidgets()
        }
    }

    fun toggleSubtaskCompletion(taskId: String, subtaskId: String) {
        val task = uiState.value.allTasks.find { it.id == taskId } ?: return
        val updatedSubtasks = task.subtasks.map { sub ->
            if (sub.id == subtaskId) sub.copy(isCompleted = !sub.isCompleted) else sub
        }
        val updatedTask = task.copy(subtasks = updatedSubtasks)
        viewModelScope.launch {
            repository.upsertTask(updatedTask)
            firestoreSyncManager?.pushTask(updatedTask)
        }
    }

    fun addSubtask(taskId: String, subtaskTitle: String) {
        val trimmed = subtaskTitle.trim()
        if (trimmed.isBlank()) return
        val task = uiState.value.allTasks.find { it.id == taskId } ?: return
        val newSubtask = SubtaskItem(title = trimmed, isCompleted = false)
        val updatedTask = task.copy(subtasks = task.subtasks + newSubtask)
        viewModelScope.launch {
            repository.upsertTask(updatedTask)
            firestoreSyncManager?.pushTask(updatedTask)
        }
    }

    fun deleteSubtask(taskId: String, subtaskId: String) {
        val task = uiState.value.allTasks.find { it.id == taskId } ?: return
        val updatedTask = task.copy(subtasks = task.subtasks.filterNot { it.id == subtaskId })
        viewModelScope.launch {
            repository.upsertTask(updatedTask)
            firestoreSyncManager?.pushTask(updatedTask)
        }
    }

    fun toggleTaskCompletion(taskId: String) {
        val task = uiState.value.allTasks.find { it.id == taskId } ?: return
        val nowCompleted = !task.isCompleted
        val nowMillis = System.currentTimeMillis()
        val rule = task.recurrenceRule

        viewModelScope.launch {
            if (nowCompleted && rule != null && rule.isRecurring) {
                val completedOccurrence = task.copy(
                    isCompleted = true,
                    recurrenceRule = null,
                    completedAt = nowMillis
                )
                val anchorDay = task.dueDateEpochDay ?: LocalDate.now().toEpochDay()
                val nextDueEpochDay = rule.nextOccurrenceAfter(anchorDay)
                val nextOccurrence = task.copy(
                    id = UUID.randomUUID().toString(),
                    dueDateEpochDay = nextDueEpochDay,
                    isCompleted = false,
                    subtasks = task.subtasks.map { it.copy(isCompleted = false) },
                    recurrenceRule = rule,
                    createdAt = nowMillis,
                    completedAt = null
                )
                repository.upsertTasks(listOf(completedOccurrence, nextOccurrence))
                firestoreSyncManager?.pushTask(completedOccurrence)
                firestoreSyncManager?.pushTask(nextOccurrence)
            } else {
                val updatedTask = task.copy(
                    isCompleted = nowCompleted,
                    completedAt = if (nowCompleted) nowMillis else null
                )
                repository.upsertTask(updatedTask)
                firestoreSyncManager?.pushTask(updatedTask)
            }
            notifyWidgets()
        }
    }

    fun toggleTaskFlag(taskId: String) {
        val task = uiState.value.allTasks.find { it.id == taskId } ?: return
        val updatedTask = task.copy(isFlagged = !task.isFlagged)
        viewModelScope.launch {
            repository.upsertTask(updatedTask)
            firestoreSyncManager?.pushTask(updatedTask)
            notifyWidgets()
        }
    }

    fun assignTaskDate(taskId: String, dueDateEpochDay: Long?) {
        val task = uiState.value.allTasks.find { it.id == taskId } ?: return
        val updatedTask = task.copy(dueDateEpochDay = dueDateEpochDay)
        viewModelScope.launch {
            repository.upsertTask(updatedTask)
            firestoreSyncManager?.pushTask(updatedTask)
            notifyWidgets()
        }
    }

    /** Inline edit of a task's title and notes from the task row. */
    fun updateTaskText(taskId: String, title: String, notes: String) {
        val task = uiState.value.allTasks.find { it.id == taskId } ?: return
        if (title.isBlank()) return
        val updatedTask = task.copy(title = title.trim(), notes = notes.trim())
        viewModelScope.launch {
            repository.upsertTask(updatedTask)
            firestoreSyncManager?.pushTask(updatedTask)
            notifyWidgets()
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            repository.deleteTask(taskId)
            firestoreSyncManager?.deleteRemoteTask(taskId)
            notifyWidgets()
        }
    }

    fun updateAccessibility(transform: (AccessibilityPreferences) -> AccessibilityPreferences) {
        viewModelScope.launch {
            repository.updateAccessibilityPreferences(transform)
            val updated = repository.accessibilityPreferences.value
            firestoreSyncManager?.pushPreferences(updated)
            appContext?.let { FlowGlassWidgetProvider.requestWidgetUpdate(it) }
        }
    }

    fun getGoogleSignInIntent(): Intent? = firestoreSyncManager?.getGoogleSignInIntent()

    fun onGoogleSignInResult(data: Intent?) {
        viewModelScope.launch {
            firestoreSyncManager?.handleGoogleSignInResult(data)
        }
    }

    fun signInWithEmail(email: String, password: String, isSignUp: Boolean) {
        viewModelScope.launch {
            firestoreSyncManager?.signInWithEmail(email, password, isSignUp)
        }
    }

    fun signOutCloud() {
        firestoreSyncManager?.signOut()
    }

    fun syncWithCloudNow() {
        viewModelScope.launch {
            firestoreSyncManager?.syncAllNow()
        }
    }

    fun updateFirebaseConfig(config: FirebaseCloudConfig) {
        firestoreSyncManager?.updateFirebaseConfig(config)
    }

    fun selectCalendarDate(date: LocalDate) {
        _localFlags.update { it.copy(selectedCalendarDate = date) }
    }

    fun toggleCalendarEventCompletion(eventId: String) {
        viewModelScope.launch {
            val event = repository.getAllCalendarEvents().firstOrNull { it.id == eventId } ?: return@launch
            val newCompleted = !event.isCompleted
            val completedAt = if (newCompleted) System.currentTimeMillis() else null
            repository.updateCalendarEventCompletion(eventId, newCompleted, completedAt)
            notifyWidgets()
        }
    }

    fun importDeviceCalendars() {
        val manager = calendarImportManager ?: return
        viewModelScope.launch {
            _localFlags.update { it.copy(isCalendarImporting = true, calendarImportMessage = "Syncing device calendars...") }
            val count = manager.importDeviceCalendarEvents()
            _localFlags.update {
                it.copy(
                    isCalendarImporting = false,
                    calendarImportMessage = if (count > 0) "Successfully imported $count calendar events!" else "No events found or calendar permission required"
                )
            }
            notifyWidgets()
        }
    }

    fun importIcsFromUri(uri: Uri) {
        val manager = calendarImportManager ?: return
        viewModelScope.launch {
            _localFlags.update { it.copy(isCalendarImporting = true, calendarImportMessage = "Importing .ics calendar...") }
            val count = manager.importIcsFromUri(uri)
            _localFlags.update {
                it.copy(
                    isCalendarImporting = false,
                    calendarImportMessage = if (count > 0) "Successfully imported $count events from .ics!" else "Could not read any events from .ics file"
                )
            }
            notifyWidgets()
        }
    }

    fun clearCalendarImportMessage() {
        _localFlags.update { it.copy(calendarImportMessage = null) }
    }

    companion object {
        fun provideFactory(
            repository: FlowRepository,
            firestoreSyncManager: FirestoreSyncManager? = null,
            appContext: Context? = null,
            calendarImportManager: CalendarImportManager? = null
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(FlowViewModel::class.java)) {
                        return FlowViewModel(
                            repository = repository,
                            firestoreSyncManager = firestoreSyncManager,
                            appContext = appContext,
                            calendarImportManager = calendarImportManager
                        ) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}
