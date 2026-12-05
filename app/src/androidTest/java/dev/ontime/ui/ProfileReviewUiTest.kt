package dev.ontime.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileReviewUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun editableScheduleRowKeepsAnAccessibleActionAtLargeText() {
        val edits = mutableIntStateOf(0)
        composeRule.setContent {
            OnTimeTheme {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                    Column(Modifier.width(288.dp)) {
                        EditablePolicyRow("Saturday end", "15:30") { edits.intValue++ }
                    }
                }
            }
        }

        composeRule.onNodeWithText("15:30").assertExists()
        composeRule.onNodeWithText("Saturday end")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHasClickAction()
            .performClick()
        composeRule.runOnIdle { assertEquals(1, edits.intValue) }
    }

    @Test fun missingCloudRecordOffersReviewNotAnImmediateRemoval() {
        val reviews = mutableIntStateOf(0)
        composeRule.setContent {
            OnTimeTheme {
                SyncConflictCard(syncConflictCopy("missing"), "2026-12-05", emptyList()) {
                    reviews.intValue++
                }
            }
        }

        composeRule.onNodeWithText("No matching cloud record").assertExists()
        composeRule.onNodeWithText("Archive local edit").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(0, reviews.intValue) }
        composeRule.onNodeWithText("Review missing record").performClick()
        composeRule.runOnIdle { assertEquals(1, reviews.intValue) }
    }
}
