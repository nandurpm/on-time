package dev.ontime.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccessibilityUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun dailyNoticeFallsBackOfflineAndOnlyShowsOncePerDate() {
        val base = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val context = object : android.content.ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("daily_notice_instrumentation", mode)
        }
        val prefs = context.getSharedPreferences("daily_notice", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val date = mutableStateOf(java.time.LocalDate.of(2026, 12, 5))
        val opening = mutableIntStateOf(0)
        try {
            composeRule.setContent {
                OnTimeTheme {
                    DailyNoticeDialog(context, true, opening.intValue, true, date.value, { date.value }, loadImage = { null })
                }
            }
            composeRule.onNodeWithText("ON TIME daily notice").assertExists()
            composeRule.onNodeWithText("Close").performClick()
            composeRule.runOnIdle { opening.intValue++ }
            composeRule.onNodeWithText("ON TIME daily notice").assertDoesNotExist()
            composeRule.runOnIdle { date.value = date.value.plusDays(1) }
            composeRule.onNodeWithText("ON TIME daily notice").assertExists()
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test fun christmasNoticeUsesSeparateDailyKeyAndDisappearsAtExpiry() {
        val base = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val context = object : android.content.ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("christmas_notice_instrumentation", mode)
        }
        val prefs = context.getSharedPreferences("daily_notice", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val date = java.time.LocalDate.of(2026, 12, 25)
        val opening = mutableIntStateOf(0)
        val christmas = mutableStateOf(false)
        try {
            composeRule.setContent {
                OnTimeTheme {
                    DailyNoticeDialog(
                        context, true, opening.intValue, true, date, { date },
                        loadImage = { null },
                        christmas = christmas.value,
                        currentChristmas = { christmas.value },
                    )
                }
            }
            composeRule.onNodeWithText("ON TIME daily notice").assertExists()
            composeRule.onNodeWithText("Close").performClick()
            composeRule.runOnIdle { christmas.value = true }
            composeRule.onNodeWithText("Merry Christmas").assertExists()
            composeRule.runOnIdle { christmas.value = false }
            composeRule.onNodeWithText("Merry Christmas").assertDoesNotExist()
            composeRule.runOnIdle { christmas.value = true; opening.intValue++ }
            composeRule.onNodeWithText("Merry Christmas").assertDoesNotExist()
            composeRule.runOnIdle {
                assertEquals(date.toString(), prefs.getString("shown_on", null))
                assertEquals(date.toString(), prefs.getString("christmas_2026_shown_on", null))
            }
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test fun settingsToggleExposesSwitchRoleAndChangesFromItsLabel() {
        val checked = mutableStateOf(false)
        composeRule.setContent {
            OnTimeTheme {
                Toggle("Daily backup", checked.value) { checked.value = it }
            }
        }

        composeRule.onNodeWithText("Daily backup")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOff()
            .performClick()
        composeRule.onNodeWithText("Daily backup").assertIsOn()
    }

    @Test fun accessibleSwipePunchOpensConfirmationBeforePunchCallback() {
        val requestedPunch = mutableStateOf(false)
        val punchCount = mutableIntStateOf(0)
        composeRule.setContent {
            OnTimeTheme {
                Column {
                    SwipePunchAction(
                        label = "Punch In",
                        kind = PunchSwipeKind.IN,
                        enabled = true,
                        onAccessiblePunch = { requestedPunch.value = true },
                        onPunch = { punchCount.intValue++ },
                    )
                    if (requestedPunch.value) {
                        PunchConfirmationDialog(
                            isPunchIn = true,
                            onDismiss = { requestedPunch.value = false },
                            onConfirm = { requestedPunch.value = false; punchCount.intValue++ },
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithText("Punch In with confirmation").performClick()
        composeRule.onNodeWithText("Confirm Punch In").assertExists()
        composeRule.runOnIdle { assertEquals(0, punchCount.intValue) }
        composeRule.onNodeWithText("Confirm").performClick()
        composeRule.runOnIdle { assertEquals(1, punchCount.intValue) }
    }

    @Test fun previousDayAccessiblePunchOutConfirmsTheDateBeforeRecording() {
        val punchCount = mutableIntStateOf(0)
        composeRule.setContent {
            OnTimeTheme {
                PreviousPunchOutAction(date = "2026-12-03", enabled = true) { punchCount.intValue++ }
            }
        }

        fun openConfirmation() {
            composeRule.onNodeWithText("Punch Out for 2026-12-03 with confirmation").performClick()
            composeRule.onNodeWithText("Confirm Punch Out").assertExists()
            composeRule.onNodeWithText("This will record the current time as Punch Out for 2026-12-03.").assertExists()
        }
        openConfirmation()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertEquals(0, punchCount.intValue) }
        openConfirmation()
        composeRule.onNodeWithText("Confirm").performClick()
        composeRule.runOnIdle { assertEquals(1, punchCount.intValue) }
    }

    @Test fun punchInSwipeTracksTheDragAndChangesToPunchOutAfterRelease() {
        val punchCount = mutableIntStateOf(0)
        composeRule.setContent {
            OnTimeTheme {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                    Column(Modifier.width(288.dp)) {
                        SwipePunchAction(
                            label = if (punchCount.intValue == 0) "Punch In" else "Punch Out",
                            kind = if (punchCount.intValue == 0) PunchSwipeKind.IN else PunchSwipeKind.OUT,
                            enabled = true,
                            onAccessiblePunch = {},
                            onPunch = { punchCount.intValue++ },
                        )
                    }
                }
            }
        }

        val track = composeRule.onNodeWithTag("punch-swipe-track", useUnmergedTree = true)
        val handle = composeRule.onNodeWithTag("punch-swipe-handle", useUnmergedTree = true)
        val restingX = handle.fetchSemanticsNode().boundsInRoot.left
        track.performTouchInput {
            down(Offset(width * .12f, height * .5f))
            moveTo(Offset(width * .34f, height * .5f))
        }
        assertTrue(handle.fetchSemanticsNode().boundsInRoot.left > restingX)
        composeRule.runOnIdle { assertEquals(0, punchCount.intValue) }
        track.performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals(restingX, handle.fetchSemanticsNode().boundsInRoot.left, 1f)
        composeRule.runOnIdle { assertEquals(0, punchCount.intValue) }

        track.performTouchInput { swipe(Offset(width * .12f, height * .5f), Offset(width * .9f, height * .5f)) }
        composeRule.runOnIdle { assertEquals(1, punchCount.intValue) }
        composeRule.onNodeWithText("Punch Out with confirmation").assertExists()
    }

    @Test fun cancellingPunchConfirmationDoesNotInvokePunchCallback() {
        val confirmed = mutableIntStateOf(0)
        val dismissed = mutableIntStateOf(0)
        composeRule.setContent {
            OnTimeTheme {
                PunchConfirmationDialog(
                    isPunchIn = true,
                    onDismiss = { dismissed.intValue++ },
                    onConfirm = { confirmed.intValue++ },
                )
            }
        }

        composeRule.onNodeWithText("Confirm Punch In").assertExists()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle {
            assertEquals(0, confirmed.intValue)
            assertEquals(1, dismissed.intValue)
        }
    }
}
