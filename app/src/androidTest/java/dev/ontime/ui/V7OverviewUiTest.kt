package dev.ontime.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ontime.data.Day
import dev.ontime.domain.HOLIDAY_SWAPS_KEY
import dev.ontime.domain.HolidaySwap
import dev.ontime.domain.encodeHolidaySwaps
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class V7OverviewUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun calendarCanInspectASwappedSundayWithoutEditingAttendance() {
        val today = LocalDate.parse("2026-12-05")
        val swap = HolidaySwap(today.plusDays(1), today.plusDays(6), extendSaturday = true)
        val settings = mapOf(HOLIDAY_SWAPS_KEY to encodeHolidaySwaps(listOf(swap)))
        composeRule.setContent {
            OnTimeTheme {
                Column(Modifier.width(360.dp).verticalScroll(rememberScrollState())) {
                    WorkCalendarOverview(settings, emptyList(), today)
                }
            }
        }

        composeRule.onNodeWithText("Extended Saturday (holiday swap)").assertExists()
        composeRule.onNodeWithContentDescription("Sunday, 6 December 2026, Working Sunday (holiday swap)")
            .assertHasClickAction()
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("Replacement holiday: Fri, 11 Dec").assertExists()
        composeRule.onNodeWithText("Next month").performScrollTo().performClick()
        composeRule.onNodeWithText("January 2027").assertExists()
    }

    @Test fun attendanceDetailsExpandWithoutTreatingAnOpenPunchAsCompleted() {
        val today = LocalDate.parse("2026-12-08")
        val rows = listOf(
            Day("2026-12-05", inAt = 1, outAt = 2, status = "FULL_DAY", late = true),
            Day("2026-12-07", inAt = 1, status = "OPEN"),
            Day("2026-12-08", inAt = 1, status = "OPEN"),
        )
        composeRule.setContent {
            OnTimeTheme {
                Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                    AttendanceBreakdownPanel(rows, today, leaveDays = 1)
                }
            }
        }

        composeRule.onNodeWithText("Leave dates this month").assertExists()
        composeRule.onNodeWithText("Open today").assertDoesNotExist()
        composeRule.onNodeWithText("Show breakdown").assertHasClickAction().performClick()
        composeRule.onNodeWithText("Full days").assertExists()
        composeRule.onNodeWithText("Open today").assertExists()
        composeRule.onNodeWithText("Missing punch-out (past dates)").assertExists()
    }
}
