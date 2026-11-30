package com.flow.todo.launcher

import com.flow.todo.domain.model.CalendarEventItem
import com.flow.todo.domain.model.RecurrenceRule
import com.flow.todo.domain.model.RecurrenceType
import com.flow.todo.domain.model.SubtaskItem
import com.flow.todo.domain.model.TaskItem
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherDataTest {

    private val today = LocalDate.of(2026, 11, 30) // Monday
    private val zone = ZoneId.of("UTC")
    private val todayEpoch = today.toEpochDay()
    private val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun task(
        id: String,
        due: Long? = null,
        flagged: Boolean = false,
        done: Boolean = false,
        completedAt: Long? = null,
        createdAt: Long = 1L,
        recurrence: RecurrenceRule? = null,
        subtasks: List<SubtaskItem> = emptyList()
    ) = TaskItem(
        id = id, title = "Task $id", notes = "", dueDateEpochDay = due, isFlagged = flagged, isCompleted = done,
        recurrenceRule = recurrence, subtasks = subtasks, createdAt = createdAt, completedAt = completedAt
    )

    private val tasks = listOf(
        task("late", due = todayEpoch - 2),
        task("now", due = todayEpoch, flagged = true, subtasks = listOf(SubtaskItem(title = "a", isCompleted = true), SubtaskItem(title = "b"))),
        task("gym", due = todayEpoch + 1, recurrence = RecurrenceRule(type = RecurrenceType.WEEKLY)),
        task("someday"),
        task("done", due = todayEpoch, done = true, completedAt = startOfToday + 3_600_000),
        task("old", done = true, completedAt = startOfToday - 3_600_000),
    )

    private val events = listOf(
        CalendarEventItem(
            id = "e1", title = "Standup", calendarDisplayName = "Work", calendarColorHex = 0xFF2F6BFF,
            startEpochMillis = startOfToday + 9 * 3_600_000, endEpochMillis = startOfToday + 9 * 3_600_000 + 900_000,
            isCompleted = true, location = "Room 4"
        ),
        CalendarEventItem(
            id = "e2", title = "Tomorrow", startEpochMillis = startOfToday + 30 * 3_600_000, endEpochMillis = startOfToday + 31 * 3_600_000
        ),
    )

    private fun summary() = LauncherSummary.json(tasks, events, today, zone, Locale.US)

    @Test
    fun theSummaryCountsTasksAsTheTasksTabSortsThem() {
        val j = summary()
        assertEquals(1, j.getInt("v"))
        assertEquals("2026-11-30", j.getString("date"))
        assertEquals(4, j.getInt("open"))
        assertEquals(1, j.getInt("overdue"))
        assertEquals(1, j.getInt("today"))
        assertEquals(1, j.getInt("upcoming"))
        assertEquals(1, j.getInt("noDate"))
        assertEquals(1, j.getInt("flagged"))
        assertEquals(1, j.getInt("doneToday"))
        // Ring: done today (1 task + 1 event) of overdue + today + done + events (1 + 1 + 1 + 1).
        assertEquals(0.5, j.getDouble("progress"), 1e-9)
        assertEquals("flow://settings", j.getJSONObject("links").getString("settings"))
    }

    @Test
    fun openTasksComeOverdueFirstWithTheirDueLabels() {
        val list = summary().getJSONArray("tasks")
        assertEquals(listOf("late", "now", "gym", "someday"), (0 until list.length()).map { list.getJSONObject(it).getString("id") })
        val late = list.getJSONObject(0)
        assertTrue(late.getBoolean("overdue"))
        assertEquals("2d overdue", late.getString("when"))
        assertEquals("2026-11-28", late.getString("due"))
        val now = list.getJSONObject(1)
        assertTrue(now.getBoolean("flagged"))
        assertEquals(2, now.getInt("subtasks"))
        assertEquals(1, now.getInt("subtasksDone"))
        assertTrue(list.getJSONObject(2).getBoolean("recurring"))
        assertTrue(list.getJSONObject(3).isNull("due"))
        assertTrue(list.getJSONObject(3).isNull("when"))
    }

    @Test
    fun onlyTodaysEventsAreSharedInUnixSeconds() {
        val j = summary()
        assertEquals(1, j.getInt("eventsToday"))
        assertEquals(1, j.getInt("eventsDone"))
        val e = j.getJSONArray("events").getJSONObject(0)
        assertEquals("Standup", e.getString("title"))
        assertEquals((startOfToday + 9 * 3_600_000) / 1000, e.getLong("start"))
        assertEquals("#2f6bff", e.getString("color"))
        assertEquals("Work", e.getString("calendar"))
        assertTrue(e.getBoolean("done"))
    }

    @Test
    fun withNothingYetItSaysSo() {
        val j = LauncherSummary.json(emptyList(), emptyList(), today, zone, Locale.US)
        assertEquals(0, j.getInt("open"))
        assertEquals(0.0, j.getDouble("progress"), 0.0)
        assertEquals(0, j.getJSONArray("tasks").length())
    }

    private class MemorySets : PackageSets {
        val map = mutableMapOf<String, Set<String>>()
        override fun get(key: String) = map[key].orEmpty()
        override fun put(values: Map<String, Set<String>>) { map.putAll(values) }
    }

    @Test
    fun noLauncherMayReadUntilAllowedAndOneThatAskedIsListed() {
        var changes = 0
        val access = LauncherAccess(MemorySets(), label = { "Omalauncher" }, onChange = { changes++ })
        assertFalse(access.allowed("dev.omalauncher"))
        assertEquals(emptyList<LauncherApp>(), access.apps.value)
        access.asked("dev.omalauncher")
        assertEquals(listOf(LauncherApp("dev.omalauncher", "Omalauncher", false)), access.apps.value)
        assertEquals(0, changes)
        access.setAllowed("dev.omalauncher", true)
        assertTrue(access.allowed("dev.omalauncher"))
        assertEquals(1, changes)
        access.setAllowed("dev.omalauncher", false)
        assertFalse(access.allowed("dev.omalauncher"))
        // Turned off, it stays listed, to turn on again.
        assertEquals(1, access.apps.value.size)
        assertEquals(2, changes)
    }

    @Test
    fun theSettingsLinkOpensSettings() {
        assertEquals(
            com.flow.todo.system.FlowDeepLinkCommand.OpenSettings,
            com.flow.todo.system.FlowDeepLink.resolveUri("settings", null, emptyMap())
        )
    }
}
