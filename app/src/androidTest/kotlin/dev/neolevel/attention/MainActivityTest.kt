package dev.neolevel.attention

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.neolevel.attention.domain.model.TaskInput
import dev.neolevel.attention.domain.plan.AcceptResult
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class MainActivityTest {
    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private fun launchApp(): MutableClock {
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val fixedNow = java.time.LocalDate.now()
            .atTime(10, 0)
            .atZone(java.time.ZoneId.systemDefault())
            .toInstant()
        val clock = MutableClock(fixedNow)
        application.container.overrideClockForTests(clock)
        val executor = Executors.newSingleThreadExecutor()
        try {
            executor.submit {
                application.container.clearAllTablesForTests()
            }.get()
        } finally {
            executor.shutdown()
        }
        ActivityScenario.launch(MainActivity::class.java)
        return clock
    }

    private class MutableClock(var instant: java.time.Instant) : dev.neolevel.attention.domain.Clock {
        override fun now(): java.time.Instant = instant
    }

    @Test
    fun inboxShowsTitle() {
        launchApp()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription("Добавить задачу").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Добавить задачу").assertExists()
        composeTestRule.onNodeWithText("Входящие").assertExists()
    }

    @Test
    fun createEditAndDeleteTask() {
        launchApp()
        val title = "Тестовая задача ${System.currentTimeMillis()}"
        val updatedTitle = "$title обновлённая"
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription("Добавить задачу").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Добавить задачу").performClick()
        composeTestRule.onNodeWithText("Название").performTextInput(title)
        composeTestRule.onNodeWithText("Сохранить").performClick()

        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(title).assertIsDisplayed()

        composeTestRule.onNodeWithText("Изменить").performClick()
        composeTestRule.onNodeWithText("Изменить задачу").assertExists()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Название").performTextReplacement(updatedTitle)
        composeTestRule.onNodeWithText("Сохранить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(updatedTitle).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithContentDescription("Удалить задачу").performClick()
        composeTestRule.onNodeWithText("Удалить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText(updatedTitle).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun outcomeMarkingFlow() {
        launchApp()
        val title = "Исход ${System.currentTimeMillis()}"
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription("Добавить задачу").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Добавить задачу").performClick()
        composeTestRule.onNodeWithText("Название").performTextInput(title)
        composeTestRule.onNodeWithText("Длительность, минуты").performTextInput("30")
        composeTestRule.onNodeWithText("Сохранить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("nav_plan").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(title).performClick()
        composeTestRule.onNodeWithTag("create_plan_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр плана").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Принять").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Пропустить").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Пропустить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Снять отметку").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Пропущено").assertExists()

        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("nav_plan").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Снять отметку").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Снять отметку").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Пропустить").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Выполнено").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Снять отметку").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription("Добавить задачу").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().forEach { node ->
            error("completed task $title still visible in inbox: $node")
        }
    }

    @Test
    fun createPlanPreviewAndCancelKeepsTask() {
        launchApp()
        val title = "План ${System.currentTimeMillis()}"
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription("Добавить задачу").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Добавить задачу").performClick()
        composeTestRule.onNodeWithText("Название").performTextInput(title)
        composeTestRule.onNodeWithText("Длительность, минуты").performTextInput("30")
        composeTestRule.onNodeWithText("Сохранить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("nav_plan").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Составить план").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(title).performClick()
        composeTestRule.onNodeWithTag("create_plan_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр плана").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр плана").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Предпросмотр плана").assertIsDisplayed()
        composeTestRule.onNodeWithText("Отменить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Черновик отменён").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(title).assertExists()
    }

    @Test
    fun draftEditsPinRemoveRestore() {
        launchApp()
        val title = "Правки ${System.currentTimeMillis()}"
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription("Добавить задачу").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Добавить задачу").performClick()
        composeTestRule.onNodeWithText("Название").performTextInput(title)
        composeTestRule.onNodeWithText("Длительность, минуты").performTextInput("30")
        composeTestRule.onNodeWithText("Сохранить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("nav_plan").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(title).performClick()
        composeTestRule.onNodeWithTag("create_plan_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр плана").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Закрепить").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Закрепить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Открепить").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Открепить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Закрепить").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Убрать").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Убранные из черновика").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Вернуть").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Закрепить").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Принять").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun lateWakeAdaptationPreviewAcceptAndCancelPreserveOutcome() {
        val clock = launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val today = container.today
        val zone = container.zoneId
        val suffix = System.currentTimeMillis()
        val terminalTitle = "Готово $suffix"
        val activeTitle = "Активное $suffix"
        clock.instant = today.atTime(8, 0).atZone(zone).toInstant()
        runBlocking {
            val terminal = container.createTask(TaskInput(title = terminalTitle, durationMinutes = 30))
            val active = container.createTask(TaskInput(title = activeTitle, durationMinutes = 30))
            val initial = container.createPlanDraft(today, setOf(terminal.id, active.id), emptyMap())
            if (container.acceptPlanDraft(initial.id) != AcceptResult.Accepted) {
                error("initial plan was not accepted")
            }
            val plan = container.planRepository.getPlan(today) ?: error("plan missing")
            container.setPlanItemOutcome(plan.id, terminal.id, PlanItemOutcome.COMPLETED, null)
        }
        clock.instant = today.atTime(10, 15).atZone(zone).toInstant()

        composeTestRule.onNodeWithTag("nav_plan").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("late_wakeup").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр пересборки дня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(activeTitle, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Сдвинутые блоки").assertExists()
        if (composeTestRule.onAllNodesWithText(terminalTitle, substring = true).fetchSemanticsNodes().isNotEmpty()) {
            error("completed task must not be rebuilt in adaptation draft")
        }
        composeTestRule.onNodeWithText("Принять").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(activeTitle, substring = true).fetchSemanticsNodes().isNotEmpty() &&
                composeTestRule.onAllNodesWithText(terminalTitle, substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("manual_reschedule").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр пересборки дня").fetchSemanticsNodes().isNotEmpty()
        }
        if (composeTestRule.onAllNodesWithText(terminalTitle, substring = true).fetchSemanticsNodes().isNotEmpty()) {
            error("completed task must stay out of manual reschedule draft")
        }
        composeTestRule.onNodeWithText("Отменить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Черновик отменён").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(activeTitle, substring = true).fetchSemanticsNodes().isNotEmpty() &&
                composeTestRule.onAllNodesWithText(terminalTitle, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

}