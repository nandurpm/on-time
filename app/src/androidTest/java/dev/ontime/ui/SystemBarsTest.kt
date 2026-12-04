package dev.ontime.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ontime.data.Store
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SystemBarsTest {
    @Suppress("DEPRECATION")
    @Test fun explicitDarkAppearanceAlsoDarkensLegacySystemBarBackgrounds() = runBlocking {
        assumeTrue(Build.VERSION.SDK_INT < 35)
        val store = Store.get(ApplicationProvider.getApplicationContext<Context>())
        val previous = store.settings.first()["appearance"] ?: "System"
        val expected = DarkPalette.paper.toArgb()
        try {
            store.setting("appearance", "Dark")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                var colors = 0 to 0
                val deadline = SystemClock.elapsedRealtime() + 5000
                while (SystemClock.elapsedRealtime() < deadline) {
                    scenario.onActivity { colors = it.window.statusBarColor to it.window.navigationBarColor }
                    if (colors == expected to expected) break
                    SystemClock.sleep(100)
                }
                assertEquals(expected to expected, colors)
            }
        } finally {
            store.setting("appearance", previous)
        }
    }
}
