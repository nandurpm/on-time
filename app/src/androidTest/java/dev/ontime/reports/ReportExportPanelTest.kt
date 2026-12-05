package dev.ontime.reports

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ontime.data.Profile
import dev.ontime.ui.OnTimeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ReportExportPanelTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectedPeriodAndAllExportActionsRemainAccessibleAtLargeText() {
        val start = LocalDate.of(2026, 11, 1)
        val ledger = Ledger(emptyList(), Profile(), emptyList(), emptyList(), emptyList(), emptyMap())
        val report = PeriodReport(ledger, start, start.plusDays(29), start.plusDays(17))
        compose.setContent {
            val density = LocalDensity.current.density
            OnTimeTheme {
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.65f)) {
                    Column(Modifier.width(290.dp).verticalScroll(rememberScrollState())) {
                        ReportExportPanel(report)
                    }
                }
            }
        }
        compose.onNodeWithText("1 Nov 2026 to 30 Nov 2026").assertExists()
        compose.onNodeWithText("Attendance calculated through 18 Nov 2026.").assertExists()
        for (label in listOf("Save PDF", "Share PDF", "Save Excel", "Share Excel")) {
            compose.onNodeWithText(label).performScrollTo().assertHasClickAction()
        }
    }
}
