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
import java.util.concurrent.Executors
import org.junit.Rule
import org.junit.Test

class MainActivityTest {
    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private fun launchApp() {
        val application = ApplicationProvider.getApplicationContext<AttentionApplication>()
        val fixedNow = java.time.LocalDate.now()
            .atTime(10, 0)
            .atZone(java.time.ZoneId.systemDefault())
            .toInstant()
        application.container.overrideClockForTests(
            object : dev.neolevel.attention.domain.Clock {
                override fun now(): java.time.Instant = fixedNow
            },
        )
        val executor = Executors.newSingleThreadExecutor()
        try {
            executor.submit {
                application.container.clearAllTablesForTests()
            }.get()
        } finally {
            executor.shutdown()
        }
        ActivityScenario.launch(MainActivity::class.java)
    }

    @Test
    fun inboxShowsTitle() {
        launchApp()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Сегодня").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("open_inbox").performClick()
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
        composeTestRule.onNodeWithTag("open_inbox").performClick()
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
        composeTestRule.onNodeWithTag("open_inbox").performClick()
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

        composeTestRule.onNodeWithTag("open_today").performClick()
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

        composeTestRule.onNodeWithTag("open_inbox").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("open_today").performClick()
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

        composeTestRule.onNodeWithTag("open_inbox").performClick()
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
        composeTestRule.onNodeWithTag("open_inbox").performClick()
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

        composeTestRule.onNodeWithTag("open_today").performClick()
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
        composeTestRule.onNodeWithTag("open_inbox").performClick()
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

        composeTestRule.onNodeWithTag("open_today").performClick()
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
}