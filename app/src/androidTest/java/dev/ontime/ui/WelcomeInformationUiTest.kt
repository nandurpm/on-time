package dev.ontime.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WelcomeInformationUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun profileWelcomeContentScrollsAndClosesAtLargeText() {
        val returns = mutableIntStateOf(0)
        composeRule.setContent {
            OnTimeTheme {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                    // Match the production parent: one vertically scrolling list around the section.
                    LazyColumn(Modifier.width(288.dp).height(280.dp)) {
                        item {
                            Section("") {
                                WelcomeContent(actionLabel = "Done", onContinue = { returns.intValue++ })
                            }
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("Welcome to ON TIME").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Done").performScrollTo().assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, returns.intValue) }
    }

    @Test fun onboardingStillUsesGetStarted() {
        val continues = mutableIntStateOf(0)
        composeRule.setContent {
            OnTimeTheme {
                WelcomeScreen { continues.intValue++ }
            }
        }

        composeRule.onNodeWithText("Get started").performScrollTo().assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, continues.intValue) }
    }
}
