package com.flow.todo.system

import com.flow.todo.domain.model.RecurrenceType
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowDeepLinkTest {

    private val today = LocalDate.of(2026, 11, 29) // Sunday

    @Test
    fun instantAddParsesNaturalLanguageDueDateFlagAndSubtasks() {
        val cmd = FlowDeepLink.resolveUri(
            host = "add",
            path = null,
            queryParams = mapOf("q" to "Pack bags tomorrow !flag // passport // charger"),
            today = today,
            nowMillis = 1234L
        )
        assertTrue(cmd is FlowDeepLinkCommand.InstantAdd)
        val add = cmd as FlowDeepLinkCommand.InstantAdd
        assertEquals("Pack bags", add.task.title)
        assertEquals(today.plusDays(1).toEpochDay(), add.task.dueDateEpochDay)
        assertEquals("Tomorrow", add.dueDateLabel)
        assertTrue(add.task.isFlagged)
        assertEquals(listOf("passport", "charger"), add.task.subtasks.map { it.title })
        assertEquals(1234L, add.task.createdAt)
    }

    @Test
    fun instantAddSupportsRecurrenceAndAutoDueDate() {
        val cmd = FlowDeepLink.resolveUri(
            host = "add",
            path = null,
            queryParams = mapOf("title" to "Gym every monday"),
            today = today
        )
        assertTrue(cmd is FlowDeepLinkCommand.InstantAdd)
        val add = cmd as FlowDeepLinkCommand.InstantAdd
        assertEquals("Gym", add.task.title)
        assertNotNull(add.task.recurrenceRule)
        assertEquals(RecurrenceType.WEEKLY, add.task.recurrenceRule?.type)
        assertEquals(DayOfWeek.MONDAY, add.task.recurrenceRule?.dayOfWeek)
        assertEquals(LocalDate.of(2026, 11, 30).toEpochDay(), add.task.dueDateEpochDay)
    }

    @Test
    fun explicitDueFlagAndNotesOverrideParsedDefaults() {
        val cmd = FlowDeepLink.resolveUri(
            host = "add",
            path = null,
            queryParams = mapOf(
                "q" to "Submit expense report",
                "due" to "2026-12-05",
                "flag" to "true",
                "notes" to "Include hotel receipt"
            ),
            today = today
        )
        val add = cmd as FlowDeepLinkCommand.InstantAdd
        assertEquals("Submit expense report", add.task.title)
        assertEquals(LocalDate.of(2026, 12, 5).toEpochDay(), add.task.dueDateEpochDay)
        assertTrue(add.task.isFlagged)
        assertEquals("Include hotel receipt", add.task.notes)
    }

    @Test
    fun blankAddOrDraftModeOpensQuickCapture() {
        val blank = FlowDeepLink.resolveUri(host = "add", path = null, queryParams = emptyMap(), today = today)
        assertEquals(FlowDeepLinkCommand.OpenQuickCapture(initialTitle = "", autoStartVoice = false), blank)

        val draft = FlowDeepLink.resolveUri(
            host = "add",
            path = null,
            queryParams = mapOf("q" to "Plan trip", "mode" to "draft"),
            today = today
        )
        assertEquals(FlowDeepLinkCommand.OpenQuickCapture(initialTitle = "Plan trip", autoStartVoice = false), draft)
    }

    @Test
    fun captureVoiceTodayAndCalendarRoutesResolve() {
        assertEquals(
            FlowDeepLinkCommand.OpenQuickCapture(initialTitle = "Buy coffee", autoStartVoice = false),
            FlowDeepLink.resolveUri(host = "capture", path = null, queryParams = mapOf("q" to "Buy coffee"))
        )
        assertEquals(
            FlowDeepLinkCommand.OpenQuickCapture(initialTitle = "", autoStartVoice = true),
            FlowDeepLink.resolveUri(host = "voice", path = null, queryParams = emptyMap())
        )
        assertEquals(
            FlowDeepLinkCommand.OpenToday,
            FlowDeepLink.resolveUri(host = "today", path = null, queryParams = emptyMap())
        )
        assertEquals(
            FlowDeepLinkCommand.OpenCalendar,
            FlowDeepLink.resolveUri(host = "calendar", path = null, queryParams = emptyMap())
        )
    }

    @Test
    fun toastFormattingIncludesMetadata() {
        val built = FlowDeepLink.buildTaskFromInput(
            rawTitle = "Call mom tomorrow !flag",
            today = today
        )!!
        assertEquals(
            "Added: Call mom (Tomorrow • Flagged)",
            FlowDeepLink.formatConfirmationToast(built.first, built.second)
        )
        assertFalse(built.first.isCompleted)
    }
}
