package com.flow.todo.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.flow.todo.data.local.FlowDao
import com.flow.todo.data.local.toDomain
import com.flow.todo.data.local.toEntity
import com.flow.todo.domain.model.AccessibilityPreferences
import com.flow.todo.domain.model.CalendarEventItem
import com.flow.todo.domain.model.TaskItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

class FlowRepository(
    private val dao: FlowDao,
    context: Context? = null
) {
    private val sharedPreferences: SharedPreferences? = context?.applicationContext?.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _accessibilityPreferences = MutableStateFlow(loadInitialPreferences())
    val accessibilityPreferences: StateFlow<AccessibilityPreferences> = _accessibilityPreferences.asStateFlow()

    private fun loadInitialPreferences(): AccessibilityPreferences {
        val prefs = sharedPreferences ?: return AccessibilityPreferences()
        val darkThemeString = prefs.getString(KEY_DARK_THEME_OVERRIDE, "SYSTEM")
        val darkThemeOverride = when (darkThemeString) {
            "DARK" -> true
            "LIGHT" -> false
            else -> null
        }
        val stopsRaw = prefs.getString(KEY_MOMENTUM_STOP_HEXES, null)
        val loadedStops = stopsRaw
            ?.split(",")
            ?.mapNotNull { it.trim().toLongOrNull(16) }
            ?.takeIf { it.size == 5 }
            ?: com.flow.todo.domain.model.DEFAULT_MOMENTUM_STOPS_HEX

        com.flow.todo.ui.theme.MomentumSpectrum.updateStopHexes(loadedStops)

        return AccessibilityPreferences(
            reduceTransparency = prefs.getBoolean(KEY_REDUCE_TRANSPARENCY, false),
            reduceMotion = prefs.getBoolean(KEY_REDUCE_MOTION, false),
            increasedContrast = prefs.getBoolean(KEY_INCREASED_CONTRAST, false),
            darkThemeOverride = darkThemeOverride,
            useDynamicColor = prefs.getBoolean(KEY_USE_DYNAMIC_COLOR, true),
            useMomentumColorSpectrum = prefs.getBoolean(KEY_USE_MOMENTUM_SPECTRUM, true),
            momentumStopHexes = loadedStops
        )
    }

    fun observeTasks(): Flow<List<TaskItem>> = dao.observeTasks().map { entities ->
        entities.map { it.toDomain() }
    }

    suspend fun getAllTasks(): List<TaskItem> = dao.getAllTasks().map { it.toDomain() }

    suspend fun upsertTask(task: TaskItem) {
        dao.upsertTask(task.toEntity())
    }

    suspend fun upsertTasks(tasks: List<TaskItem>) {
        dao.upsertTasks(tasks.map { it.toEntity() })
    }

    suspend fun deleteTask(taskId: String) {
        dao.deleteTask(taskId)
    }

    fun observeCalendarEvents(): Flow<List<CalendarEventItem>> = dao.observeCalendarEvents().map { entities ->
        entities.map { it.toDomain() }
    }

    fun observeCalendarEventsInRange(startMillis: Long, endMillis: Long): Flow<List<CalendarEventItem>> =
        dao.observeCalendarEventsInRange(startMillis, endMillis).map { entities ->
            entities.map { it.toDomain() }
        }

    suspend fun getAllCalendarEvents(): List<CalendarEventItem> = dao.getAllCalendarEvents().map { it.toDomain() }

    suspend fun upsertCalendarEvents(events: List<CalendarEventItem>) {
        dao.upsertCalendarEvents(events.map { it.toEntity() })
    }

    suspend fun upsertCalendarEvent(event: CalendarEventItem) {
        dao.upsertCalendarEvent(event.toEntity())
    }

    suspend fun updateCalendarEventCompletion(eventId: String, isCompleted: Boolean, completedAt: Long?) {
        dao.updateCalendarEventCompletion(eventId, isCompleted, completedAt)
    }

    suspend fun deleteCalendarEvent(eventId: String) {
        dao.deleteCalendarEvent(eventId)
    }

    suspend fun clearCalendarEventsBySource(source: String) {
        dao.clearCalendarEventsBySource(source)
    }

    suspend fun updateAccessibilityPreferences(transform: (AccessibilityPreferences) -> AccessibilityPreferences) {
        val updated = transform(_accessibilityPreferences.value)
        com.flow.todo.ui.theme.MomentumSpectrum.updateStopHexes(updated.momentumStopHexes)
        _accessibilityPreferences.value = updated
        sharedPreferences?.edit()?.apply {
            putBoolean(KEY_REDUCE_TRANSPARENCY, updated.reduceTransparency)
            putBoolean(KEY_REDUCE_MOTION, updated.reduceMotion)
            putBoolean(KEY_INCREASED_CONTRAST, updated.increasedContrast)
            putBoolean(KEY_USE_DYNAMIC_COLOR, updated.useDynamicColor)
            putBoolean(KEY_USE_MOMENTUM_SPECTRUM, updated.useMomentumColorSpectrum)
            putString(
                KEY_MOMENTUM_STOP_HEXES,
                updated.momentumStopHexes.joinToString(",") { java.lang.Long.toHexString(it) }
            )
            putString(
                KEY_DARK_THEME_OVERRIDE,
                when (updated.darkThemeOverride) {
                    true -> "DARK"
                    false -> "LIGHT"
                    null -> "SYSTEM"
                }
            )
            apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "flow_accessibility_prefs"
        private const val KEY_REDUCE_TRANSPARENCY = "reduce_transparency"
        private const val KEY_REDUCE_MOTION = "reduce_motion"
        private const val KEY_INCREASED_CONTRAST = "increased_contrast"
        private const val KEY_DARK_THEME_OVERRIDE = "dark_theme_override"
        private const val KEY_USE_DYNAMIC_COLOR = "use_dynamic_color"
        private const val KEY_USE_MOMENTUM_SPECTRUM = "use_momentum_spectrum"
        private const val KEY_MOMENTUM_STOP_HEXES = "momentum_stop_hexes"
    }
}
