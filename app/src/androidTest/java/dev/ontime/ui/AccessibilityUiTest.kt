package dev.ontime.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccessibilityUiTest {
    @get:Rule val composeRule = createComposeRule()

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
