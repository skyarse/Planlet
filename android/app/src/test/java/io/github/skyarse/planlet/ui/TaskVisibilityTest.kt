package io.github.skyarse.planlet.ui

import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.data.UserSettings
import io.github.skyarse.planlet.widget.widgetTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskVisibilityTest {
    private val parent = TaskEntity("root", "p", title = "Parent", checked = true)
    private val child = TaskEntity("sub", "p", title = "Child", parentId = parent.id, dueDateIso = "2026-03-01")

    @Test
    fun openChildIsVisibleWhenParentIsComplete() {
        val ui = PlanletUiState(destination = NavDestination.AllTasks, allTasks = listOf(parent, child))
        assertEquals(listOf(child), ui.visibleTopLevelTasks())
        assertEquals(listOf(child), ui.copy(searchQuery = "child").visibleTopLevelTasks())
        val open = parent.copy(checked = false)
        assertEquals(listOf(open), ui.copy(allTasks = listOf(open, child)).visibleTopLevelTasks())
    }

    @Test
    fun todayAndWidgetRespectMidnightAndEmptyDays() {
        val tasks = listOf(child, parent.copy(checked = false, id = "other"))
        val ui = PlanletUiState(allTasks = tasks, todayIso = "2026-02-28")
        assertTrue(ui.visibleTopLevelTasks().isEmpty())
        assertTrue(widgetTasks(tasks, UserSettings.WIDGET_FILTER_TODAY, ui.todayIso).isEmpty())
        assertEquals(tasks, widgetTasks(tasks, UserSettings.WIDGET_FILTER_ALL, ui.todayIso))
        assertEquals(listOf(child), ui.copy(todayIso = "2026-03-01").visibleTopLevelTasks())
        assertEquals(listOf(child), widgetTasks(tasks, UserSettings.WIDGET_FILTER_TODAY, "2026-03-02"))
    }
}
