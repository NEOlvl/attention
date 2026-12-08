package dev.neolevel.attention

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.neolevel.attention.domain.model.TaskInput
import dev.neolevel.attention.domain.plan.AcceptResult
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test

private data class ResetSeed(
    val taskId: java.util.UUID,
    val revisionId: dev.neolevel.attention.domain.plan.RevisionId,
    val planId: dev.neolevel.attention.domain.plan.PlanId,
    val planDate: java.time.LocalDate,
)

class MainActivityTest {
    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    @After
    fun closeActivityScenario() {
        activityScenario?.close()
        activityScenario = null
    }

    private fun launchApp(showOnboarding: Boolean = false): MutableClock {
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
                if (!showOnboarding) {
                    runBlocking {
                        application.container.completeOnboarding(
                            java.time.ZoneId.systemDefault(),
                            dev.neolevel.attention.domain.settings.DayWindow.DEFAULT,
                        )
                    }
                }
            }.get()
        } finally {
            executor.shutdown()
        }
        activityScenario?.close()
        activityScenario = ActivityScenario.launch(MainActivity::class.java)
        val initialTag = if (showOnboarding) "onboarding_start" else "open_settings"
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag(initialTag).fetchSemanticsNodes().isNotEmpty()
        }
        return clock
    }


    private fun performSemanticClick(tag: String) {
        val action = composeTestRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action
        composeTestRule.runOnUiThread {
            action?.invoke()
        }
        composeTestRule.waitForIdle()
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
            composeTestRule.onAllNodesWithText("Добавить дела в пересборку?").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("confirm_manual_reschedule").performClick()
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

    @Test
    fun draftDeferDateSelectionIsAppliedOnAccept() {
        val clock = launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val today = container.today
        val zone = container.zoneId
        val suffix = System.currentTimeMillis()
        val largeTitle = "Большое $suffix"
        val smallTitle = "Малое $suffix"
        clock.instant = today.atTime(8, 0).atZone(zone).toInstant()
        val largeId = runBlocking {
            val large = container.createTask(TaskInput(title = largeTitle, durationMinutes = 600))
            val small = container.createTask(TaskInput(title = smallTitle, durationMinutes = 60))
            val initial = container.createPlanDraft(today, setOf(large.id, small.id), emptyMap())
            if (container.acceptPlanDraft(initial.id) != AcceptResult.Accepted) {
                error("initial plan was not accepted")
            }
            large.id
        }
        clock.instant = today.atTime(10, 15).atZone(zone).toInstant()
        val targetDate = today.plusDays(2)
        val targetInput = targetDate.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu"))

        composeTestRule.onNodeWithTag("nav_plan").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("manual_reschedule").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Добавить дела в пересборку?").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("confirm_manual_reschedule").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр пересборки дня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("draft_defer_date_$largeId").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Куда перенести задачу?").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("draft_defer_date_input").performTextInput(targetInput)
        composeTestRule.onNodeWithTag("draft_defer_confirm").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Будет перенесена на $targetInput", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Принять").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            val plan = container.planRepository.getPlan(today) ?: error("plan missing")
            val item = container.planRepository.getItems(plan.id).firstOrNull { it.taskId == largeId }
                ?: error("large item missing")
            if (item.outcome != PlanItemOutcome.DEFERRED || item.deferredToDate != targetDate) {
                error("defer date was not applied to plan item")
            }
            if (container.getTask(largeId)?.scheduledDate != targetDate) {
                error("defer date was not applied to task")
            }
        }
    }

    @Test
    fun resultsShowFactsByOutcome() {
        val clock = launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val today = container.today
        val zone = container.zoneId
        val suffix = System.currentTimeMillis()
        val completedTitle = "Итог выполнено $suffix"
        val skippedTitle = "Итог пропущено $suffix"
        val deferredTitle = "Итог перенесено $suffix"
        val unmarkedTitle = "Итог не отмечено $suffix"
        val targetDate = today.plusDays(2)
        val resultsDate = today.minusDays(1)
        clock.instant = resultsDate.atTime(8, 0).atZone(zone).toInstant()
        val ids = runBlocking {
            val completed = container.createTask(TaskInput(title = completedTitle, durationMinutes = 30))
            val skipped = container.createTask(TaskInput(title = skippedTitle, durationMinutes = 30))
            val deferred = container.createTask(TaskInput(title = deferredTitle, durationMinutes = 30))
            val unmarked = container.createTask(TaskInput(title = unmarkedTitle, durationMinutes = 30))
            val initial = container.createPlanDraft(
                resultsDate,
                setOf(completed.id, skipped.id, deferred.id, unmarked.id),
                emptyMap(),
            )
            if (container.acceptPlanDraft(initial.id) != AcceptResult.Accepted) {
                error("initial plan was not accepted")
            }
            val plan = container.planRepository.getPlan(resultsDate) ?: error("plan missing")
            container.setPlanItemOutcome(plan.id, completed.id, PlanItemOutcome.COMPLETED, null)
            container.setPlanItemOutcome(plan.id, skipped.id, PlanItemOutcome.SKIPPED, null)
            container.setPlanItemOutcome(plan.id, deferred.id, PlanItemOutcome.DEFERRED, targetDate)
            listOf(completed.id, skipped.id, deferred.id, unmarked.id)
        }
        clock.instant = today.atTime(10, 0).atZone(zone).toInstant()
        val resultsInput = resultsDate.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu"))

        composeTestRule.onNodeWithTag("nav_results").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Для этого дня пока нет итога", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("results_date_input").performTextReplacement(resultsInput)
        composeTestRule.onNodeWithTag("results_date_apply").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на $resultsInput", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val resultsList = composeTestRule.onNodeWithTag("results_list")
        listOf(
            2 to "results_section_COMPLETED",
            4 to "results_section_SKIPPED",
            6 to "results_section_DEFERRED",
            8 to "results_section_UNMARKED",
        ).forEach { (index, tag) ->
            resultsList.performScrollToIndex(index)
            composeTestRule.onNodeWithTag(tag).assertExists()
        }
        val itemChecks = listOf(
            Triple(3, ids[0], completedTitle),
            Triple(5, ids[1], skippedTitle),
            Triple(7, ids[2], deferredTitle),
            Triple(9, ids[3], unmarkedTitle),
        )
        itemChecks.forEach { (index, id, title) ->
            resultsList.performScrollToIndex(index)
            composeTestRule.onNodeWithTag("results_item_$id").assertExists()
            composeTestRule.onNodeWithText(title, substring = true).assertExists()
        }
        val targetInput = targetDate.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu"))
        resultsList.performScrollToIndex(7)
        composeTestRule.onNodeWithText("Перенесено на $targetInput", substring = true).assertExists()
        if (composeTestRule.onAllNodesWithText("Снять отметку").fetchSemanticsNodes().isNotEmpty()) {
            error("results must not expose unmark editing")
        }
    }

    @Test
    fun resultsCanFillOutcomeAndTransferIncompleteTasks() {
        val clock = launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val today = container.today
        val zone = container.zoneId
        val suffix = System.currentTimeMillis()
        val completedTitle = "Итог действие выполнено $suffix"
        val skippedThenInboxTitle = "Итог действие во входящие $suffix"
        val deferredTitle = "Итог действие на дату $suffix"
        val untouchedTitle = "Итог действие без отметки $suffix"
        val resultsDate = today.minusDays(1)
        val targetDate = resultsDate.plusDays(2)
        clock.instant = resultsDate.atTime(8, 0).atZone(zone).toInstant()
        val created = runBlocking {
            val completed = container.createTask(TaskInput(title = completedTitle, durationMinutes = 30))
            val skippedThenInbox = container.createTask(TaskInput(title = skippedThenInboxTitle, durationMinutes = 30))
            val deferred = container.createTask(TaskInput(title = deferredTitle, durationMinutes = 30))
            val untouched = container.createTask(TaskInput(title = untouchedTitle, durationMinutes = 30))
            val initial = container.createPlanDraft(
                resultsDate,
                setOf(completed.id, skippedThenInbox.id, deferred.id, untouched.id),
                emptyMap(),
            )
            if (container.acceptPlanDraft(initial.id) != AcceptResult.Accepted) {
                error("initial plan was not accepted")
            }
            val plan = container.planRepository.getPlan(resultsDate) ?: error("plan missing")
            CreatedResultTasks(
                planId = plan.id,
                completedId = completed.id,
                skippedThenInboxId = skippedThenInbox.id,
                deferredId = deferred.id,
                untouchedId = untouched.id,
            )
        }
        clock.instant = today.atTime(10, 0).atZone(zone).toInstant()
        val resultsInput = resultsDate.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu"))

        composeTestRule.onNodeWithTag("nav_results").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Для этого дня пока нет итога", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("results_date_input").performTextReplacement(resultsInput)
        composeTestRule.onNodeWithTag("results_date_apply").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("results_section_UNMARKED").fetchSemanticsNodes().isNotEmpty()
        }
        val resultsList = composeTestRule.onNodeWithTag("results_list")
        fun scrollToItem(tag: String) {
            resultsList.performScrollToNode(hasTestTag(tag))
        }
        fun waitForOutcome(taskId: java.util.UUID, outcome: PlanItemOutcome) {
            val deadline = System.nanoTime() + 10_000_000_000L
            while (System.nanoTime() < deadline) {
                val actual = runBlocking {
                    container.planRepository.getItems(created.planId)
                        .first { it.taskId == taskId }
                        .outcome
                }
                if (actual == outcome) return
                Thread.sleep(50)
            }
            error("outcome $outcome was not applied for task")
        }

        scrollToItem("results_item_${created.completedId}")
        performSemanticClick("results_complete_${created.completedId}")
        waitForOutcome(created.completedId, PlanItemOutcome.COMPLETED)
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Изменение сохранено").fetchSemanticsNodes().isNotEmpty()
        }

        scrollToItem("results_item_${created.skippedThenInboxId}")
        performSemanticClick("results_skip_${created.skippedThenInboxId}")
        waitForOutcome(created.skippedThenInboxId, PlanItemOutcome.SKIPPED)
        scrollToItem("results_item_${created.skippedThenInboxId}")
        performSemanticClick("results_defer_${created.skippedThenInboxId}")
        performSemanticClick("results_defer_confirm")
        waitForOutcome(created.skippedThenInboxId, PlanItemOutcome.DEFERRED)

        scrollToItem("results_item_${created.deferredId}")
        performSemanticClick("results_defer_${created.deferredId}")
        val targetInput = targetDate.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu"))
        composeTestRule.onNodeWithTag("results_defer_date_input").performTextInput(targetInput)
        performSemanticClick("results_defer_confirm")
        waitForOutcome(created.deferredId, PlanItemOutcome.DEFERRED)

        runBlocking {
            val items = container.planRepository.getItems(created.planId)
            val inboxItem = items.first { it.taskId == created.skippedThenInboxId }
            val deferredItem = items.first { it.taskId == created.deferredId }
            if (inboxItem.outcome != PlanItemOutcome.DEFERRED || inboxItem.deferredToDate != null) {
                error("inbox transfer did not produce deferred outcome without date")
            }
            if (container.getTask(created.skippedThenInboxId)?.scheduledDate != null) {
                error("inbox transfer left scheduledDate on task")
            }
            if (deferredItem.outcome != PlanItemOutcome.DEFERRED || deferredItem.deferredToDate != targetDate) {
                error("date transfer did not produce deferred outcome with target date")
            }
            if (container.getTask(created.deferredId)?.scheduledDate != targetDate) {
                error("date transfer did not update task scheduledDate")
            }
            if (items.first { it.taskId == created.untouchedId }.outcome != PlanItemOutcome.UNMARKED) {
                error("untouched item outcome changed")
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("results_defer_${created.skippedThenInboxId}")
                .fetchSemanticsNodes().isEmpty() &&
                composeTestRule.onAllNodesWithTag("results_defer_${created.deferredId}")
                    .fetchSemanticsNodes().isEmpty()
        }
    }

    private data class CreatedResultTasks(
        val planId: dev.neolevel.attention.domain.plan.PlanId,
        val completedId: java.util.UUID,
        val skippedThenInboxId: java.util.UUID,
        val deferredId: java.util.UUID,
        val untouchedId: java.util.UUID,
    )

    @Test
    fun scenarioCAdditionalTaskSelectionCancelAndAccept() {
        val clock = launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val today = container.today
        val zone = container.zoneId
        val suffix = System.currentTimeMillis()
        val existingTitle = "Уже в плане $suffix"
        val freshTitle = "Новое дело $suffix"
        clock.instant = today.atTime(8, 0).atZone(zone).toInstant()
        val itemsBefore = runBlocking {
            val existing = container.createTask(TaskInput(title = existingTitle, durationMinutes = 60))
            val initial = container.createPlanDraft(today, setOf(existing.id), emptyMap())
            if (container.acceptPlanDraft(initial.id) != AcceptResult.Accepted) {
                error("initial plan was not accepted")
            }
            val plan = container.planRepository.getPlan(today) ?: error("plan missing")
            container.planRepository.getItems(plan.id)
        }
        clock.instant = today.atTime(10, 15).atZone(zone).toInstant()

        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription("Добавить задачу").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Добавить задачу").performClick()
        composeTestRule.onNodeWithText("Название").performTextInput(freshTitle)
        composeTestRule.onNodeWithText("Длительность, минуты").performTextInput("30")
        composeTestRule.onNodeWithText("Сохранить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(freshTitle).fetchSemanticsNodes().isNotEmpty()
        }
        val freshId = runBlocking {
            container.availableTasksForPlan().firstOrNull { it.title == freshTitle }?.id
                ?: error("fresh task is not available for planning")
        }
        if (runBlocking { container.getTask(freshId)?.durationMinutes } != 30) {
            error("fresh task duration was not saved")
        }

        composeTestRule.onNodeWithTag("nav_plan").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("manual_reschedule").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Добавить дела в пересборку?").fetchSemanticsNodes().isNotEmpty()
        }
        if (composeTestRule.onAllNodesWithText(existingTitle).fetchSemanticsNodes().isNotEmpty()) {
            error("task already in the current plan must not be offered as additional")
        }
        composeTestRule.onNodeWithTag("additional_$freshId").performClick()
        composeTestRule.onNodeWithTag("additional_$freshId").assertIsOn()
        composeTestRule.onNodeWithTag("confirm_manual_reschedule").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр пересборки дня").fetchSemanticsNodes().isNotEmpty()
        }
        val draftTaskIds = runBlocking {
            val draft = container.planRepository.getDraft(today) ?: error("adaptation draft missing")
            buildSet {
                draft.result.blocks.forEach { add(it.taskId) }
                draft.result.withoutTime.forEach { add(it.taskId) }
                draft.result.proposedToMove.forEach { add(it.taskId) }
                draft.result.conflicts.forEach { addAll(it.taskIds) }
            }
        }
        if (freshId !in draftTaskIds) {
            error("selected task was not included in the adaptation draft")
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(existingTitle, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("plan_result_list").performScrollToIndex(1)
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(freshTitle, substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Отменить").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Черновик отменён").fetchSemanticsNodes().isNotEmpty()
        }
        val itemsAfterCancel = runBlocking {
            val plan = container.planRepository.getPlan(today) ?: error("plan missing after cancel")
            container.planRepository.getItems(plan.id)
        }
        if (itemsAfterCancel != itemsBefore) {
            error("cancelled adaptation changed the active plan")
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(existingTitle, substring = true).fetchSemanticsNodes().isNotEmpty() &&
                composeTestRule.onAllNodesWithText(freshTitle, substring = true).fetchSemanticsNodes().isEmpty()
        }
        composeTestRule.onNodeWithTag("nav_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(freshTitle).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("nav_plan").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("manual_reschedule").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Добавить дела в пересборку?").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("additional_$freshId").performClick()
        composeTestRule.onNodeWithTag("additional_$freshId").assertIsOn()
        composeTestRule.onNodeWithTag("confirm_manual_reschedule").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Предпросмотр пересборки дня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Принять").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("План на сегодня").fetchSemanticsNodes().isNotEmpty() &&
                composeTestRule.onAllNodesWithText(freshTitle, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val itemsAfterAccept = runBlocking {
            val plan = container.planRepository.getPlan(today) ?: error("plan missing after accept")
            container.planRepository.getItems(plan.id)
        }
        if (itemsAfterAccept.none { it.taskId == freshId && it.outcome == PlanItemOutcome.UNMARKED }) {
            error("accepted adaptation did not add the selected task to the active plan")
        }
    }

    @Test
    fun themeSelectionPersistsWithoutChangingPlannerSettingsVersion() {
        launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val settingsVersionBefore = runBlocking { container.planRepository.settingsVersion() }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("open_settings").performClick()
        composeTestRule.onNodeWithTag("theme_dark").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            runBlocking { container.observeThemePreference().first() } == dev.neolevel.attention.domain.settings.ThemePreference.DARK
        }
        val settingsVersionAfter = runBlocking { container.planRepository.settingsVersion() }
        if (settingsVersionBefore != settingsVersionAfter) {
            error("theme selection must not invalidate planner drafts")
        }
    }

    @Test
    fun dayWindowSettingAppliesOnlyToNewPlanDrafts() {
        val clock = launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val today = container.today
        val tomorrow = today.plusDays(1)
        val zone = container.zoneId
        clock.instant = today.atTime(10, 0).atZone(zone).toInstant()
        val existingBefore = runBlocking {
            val existing = container.createTask(TaskInput(title = "Подтверждённый план ${System.currentTimeMillis()}", durationMinutes = 30))
            val initial = container.createPlanDraft(today, setOf(existing.id), emptyMap())
            if (container.acceptPlanDraft(initial.id) != AcceptResult.Accepted) {
                error("initial plan was not accepted")
            }
            val plan = container.planRepository.getPlan(today) ?: error("plan missing")
            plan to container.planRepository.getItems(plan.id)
        }
        val settingsVersionBefore = runBlocking { container.planRepository.settingsVersion() }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("open_settings").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("window_save").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("window_start_input").performTextReplacement("09:00")
        composeTestRule.onNodeWithTag("window_end_input").performTextReplacement("08:00")
        composeTestRule.onNodeWithTag("window_save").performClick()
        composeTestRule.onNodeWithText("Введи начало раньше конца в формате ЧЧ:ММ").assertExists()
        if (runBlocking { container.planRepository.settingsVersion() } != settingsVersionBefore) {
            error("invalid window changed planner settings")
        }
        composeTestRule.onNodeWithTag("window_end_input").performTextReplacement("13:30")
        composeTestRule.onNodeWithTag("window_save").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            runBlocking { container.planRepository.settingsVersion() } == settingsVersionBefore + 1
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Окно сохранено. Новые планы будут использовать его, а подтверждённые останутся без изменений.").fetchSemanticsNodes().isNotEmpty()
        }
        val existingAfter = runBlocking {
            val plan = container.planRepository.getPlan(today) ?: error("plan missing after settings change")
            plan to container.planRepository.getItems(plan.id)
        }
        if (existingAfter != existingBefore) {
            error("day window setting rewrote the existing plan")
        }
        val taskId = runBlocking {
            container.createTask(TaskInput(title = "Окно ${System.currentTimeMillis()}", durationMinutes = 30)).id
        }
        val revision = runBlocking { container.createPlanDraft(tomorrow, setOf(taskId), emptyMap()) }
        if (revision.windowStart.atZone(zone).toLocalTime() != java.time.LocalTime.of(9, 0) ||
            revision.windowEnd.atZone(zone).toLocalTime() != java.time.LocalTime.of(13, 30)
        ) {
            error("configured window was not applied to new draft")
        }
    }


    @Test
    fun timeZoneSettingKeepsActivePlanAndAppliesOnlyToNewDrafts() {
        val clock = launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val today = container.today
        val systemZone = java.time.ZoneId.systemDefault()
        clock.instant = today.atTime(7, 30).atZone(systemZone).toInstant()
        val existingBefore = runBlocking {
            val existing = container.createTask(TaskInput(title = "План до смены пояса ${System.currentTimeMillis()}", durationMinutes = 30))
            val initial = container.createPlanDraft(today, setOf(existing.id), emptyMap())
            if (container.acceptPlanDraft(initial.id) != AcceptResult.Accepted) {
                error("initial plan was not accepted")
            }
            val plan = container.planRepository.getPlan(today) ?: error("plan missing")
            plan to container.planRepository.getItems(plan.id)
        }
        val instant = clock.instant
        val targetZone = listOf(
            "Pacific/Kiritimati",
            "America/New_York",
            "Australia/Sydney",
            "Pacific/Honolulu",
        ).map(java.time.ZoneId::of).firstOrNull { instant.atZone(it).toLocalDate() != today }
            ?: error("no timezone with a different local date found")
        val settingsVersionBefore = runBlocking { container.planRepository.settingsVersion() }

        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("open_settings").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("timezone_save").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("timezone_input").performTextReplacement("Invalid/Zone")
        composeTestRule.onNodeWithTag("timezone_save").performClick()
        composeTestRule.onNodeWithText("Введи корректный пояс IANA, например Europe/Moscow").assertExists()
        if (runBlocking { container.planRepository.settingsVersion() } != settingsVersionBefore) {
            error("invalid timezone changed planner settings")
        }
        composeTestRule.onNodeWithTag("timezone_input").performTextReplacement(targetZone.id)
        composeTestRule.onNodeWithTag("timezone_save").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            runBlocking { container.planRepository.settingsVersion() } == settingsVersionBefore + 1
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Пояс сохранён. Новые планы будут использовать его, а подтверждённые останутся в прежней зоне.").fetchSemanticsNodes().isNotEmpty()
        }

        val existingAfter = runBlocking {
            val plan = container.planRepository.getPlan(today) ?: error("plan missing after timezone change")
            plan to container.planRepository.getItems(plan.id)
        }
        if (existingAfter != existingBefore) {
            error("timezone setting rewrote the existing plan")
        }
        if (runBlocking { container.effectiveToday() } != today) {
            error("active confirmed plan lost priority after timezone change")
        }
        val taskId = runBlocking {
            container.createTask(TaskInput(title = "Пояс ${System.currentTimeMillis()}", durationMinutes = 30)).id
        }
        val nextDate = instant.atZone(targetZone).toLocalDate().plusDays(2)
        val revision = runBlocking { container.createPlanDraft(nextDate, setOf(taskId), emptyMap()) }
        if (revision.zoneId != targetZone ||
            revision.windowStart.atZone(targetZone).toLocalTime() != java.time.LocalTime.of(8, 0)
        ) {
            error("configured timezone was not applied to new draft")
        }
    }
    @Test
    fun onboardingPersistsZoneWindowAndContinuesToApp() {
        launchApp(showOnboarding = true)
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val settingsVersionBefore = runBlocking { container.planRepository.settingsVersion() }
        val systemZone = java.time.ZoneId.systemDefault()
        val targetZone = if (systemZone.id == "America/New_York") {
            java.time.ZoneId.of("Europe/Berlin")
        } else {
            java.time.ZoneId.of("America/New_York")
        }

        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("onboarding_start").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Спокойный план на день").assertExists()
        composeTestRule.onNodeWithText("Планировщик только предлагает изменения: вы выбираете задачи, редактируете предложение и подтверждаете результат.").assertExists()
        composeTestRule.onNodeWithText("Данные хранятся на устройстве. Нет аккаунта, сети, уведомлений и запросов разрешений.").assertExists()

        composeTestRule.onNodeWithTag("onboarding_timezone_input").performTextReplacement("Invalid/Zone")
        composeTestRule.onNodeWithTag("onboarding_list").performScrollToNode(hasTestTag("onboarding_start"))
        composeTestRule.onNodeWithTag("onboarding_start").performClick()
        composeTestRule.onNodeWithText("Введи корректный пояс IANA, например Europe/Moscow").assertExists()
        if (runBlocking { container.observeOnboardingCompleted().first() }) {
            error("invalid onboarding input completed onboarding")
        }

        composeTestRule.onNodeWithTag("onboarding_timezone_input").performTextReplacement(targetZone.id)
        composeTestRule.onNodeWithTag("onboarding_window_start_input").performTextReplacement("09:00")
        composeTestRule.onNodeWithTag("onboarding_window_end_input").performTextReplacement("13:30")
        composeTestRule.onNodeWithTag("onboarding_list").performScrollToNode(hasTestTag("onboarding_start"))
        composeTestRule.onNodeWithTag("onboarding_start").performClick()

        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("nav_inbox").fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            if (!container.observeOnboardingCompleted().first()) error("onboarding completion was not persisted")
            if (container.observeTimeZone().first() != targetZone) error("onboarding timezone was not persisted")
            val window = container.observeDayWindow().first()
            if (window.startMinuteOfDay != 9 * 60 || window.endMinuteOfDay != 13 * 60 + 30) {
                error("onboarding day window was not persisted")
            }
        }
        if (runBlocking { container.planRepository.settingsVersion() } != settingsVersionBefore + 1) {
            error("onboarding did not atomically bump planner settings version once")
        }
    }

    @Test
    fun resetLocalDataRequiresConfirmationAndReturnsToOnboarding() {
        launchApp()
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val container = application.container
        val systemZone = java.time.ZoneId.systemDefault()
        val customZone = if (systemZone.id == "America/New_York") {
            java.time.ZoneId.of("Europe/Berlin")
        } else {
            java.time.ZoneId.of("America/New_York")
        }
        val customWindow = dev.neolevel.attention.domain.settings.DayWindow(9 * 60, 13 * 60 + 30)
        val seeded = runBlocking {
            val planDate = container.today
            val task = container.createTask(TaskInput(title = "Сброс ${System.currentTimeMillis()}", durationMinutes = 30))
            val draft = container.createPlanDraft(planDate, setOf(task.id), emptyMap())
            if (container.acceptPlanDraft(draft.id) != AcceptResult.Accepted) {
                error("seed plan was not accepted")
            }
            val plan = container.planRepository.getPlan(container.today) ?: error("seed plan missing")
            container.setDayWindow(customWindow)
            container.setTimeZone(customZone)
            container.setThemePreference(dev.neolevel.attention.domain.settings.ThemePreference.DARK)
            ResetSeed(task.id, draft.id, plan.id, planDate)
        }
        val taskId = seeded.taskId
        val revisionId = seeded.revisionId
        val planId = seeded.planId
        val planDate = seeded.planDate

        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("open_settings").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("settings_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("reset_data_open"))
        composeTestRule.onNodeWithTag("reset_data_open").performClick()
        composeTestRule.onNodeWithText("Задачи, планы, черновики и настройки будут удалены без возможности восстановления. Это действие нельзя отменить.").assertExists()
        composeTestRule.onNodeWithTag("reset_data_cancel").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag("reset_data_confirm").fetchSemanticsNodes().isEmpty()
        }
        runBlocking {
            if (container.getTask(taskId) == null) error("cancelled reset deleted task")
            if (container.planRepository.getPlan(planDate) == null) error("cancelled reset deleted plan")
            if (container.observeDayWindow().first() != customWindow) error("cancelled reset changed window")
            if (container.observeTimeZone().first() != customZone) error("cancelled reset changed timezone")
        }

        composeTestRule.onNodeWithTag("reset_data_open").performClick()
        composeTestRule.onNodeWithTag("reset_data_confirm").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("onboarding_start").fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            if (container.getTask(taskId) != null) error("confirmed reset left task")
            if (container.planRepository.getPlan(planDate) != null) error("confirmed reset left plan")
            if (container.planRepository.getItems(planId).isNotEmpty()) error("confirmed reset left plan items")
            if (container.planRepository.getRevision(revisionId) != null) error("confirmed reset left revision")
            if (container.observeDayWindow().first() != dev.neolevel.attention.domain.settings.DayWindow.DEFAULT) {
                error("confirmed reset left custom window")
            }
            if (container.observeTimeZone().first() != systemZone) error("confirmed reset left custom timezone")
            if (container.observeThemePreference().first() != dev.neolevel.attention.domain.settings.ThemePreference.SYSTEM) {
                error("confirmed reset left custom theme")
            }
            if (container.observeOnboardingCompleted().first()) error("reset left onboarding completed")
            if (container.planRepository.inputVersion() != 0L || container.planRepository.settingsVersion() != 0L) {
                error("reset did not restore initial versions")
            }
        }

        composeTestRule.onNodeWithTag("onboarding_list").performScrollToNode(hasTestTag("onboarding_start"))
        composeTestRule.onNodeWithTag("onboarding_start").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithTag("nav_inbox").fetchSemanticsNodes().isNotEmpty()
        }
        if (composeTestRule.onAllNodesWithTag("settings_list").fetchSemanticsNodes().isNotEmpty()) {
            error("post-reset onboarding returned to settings instead of the main shell")
        }
    }

    private companion object {
        var activityScenario: ActivityScenario<MainActivity>? = null
    }
}
