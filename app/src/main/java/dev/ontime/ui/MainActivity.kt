package dev.ontime.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import dev.ontime.cloud.Cloud
import dev.ontime.data.*
import dev.ontime.device.AvailableUpdateNotice
import dev.ontime.device.UpdateAlerts
import dev.ontime.device.Reminders
import dev.ontime.reports.ReportsScreen
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

typealias RunAction = (String, suspend () -> Unit) -> Unit

class MainActivity : FragmentActivity() {
    private var updateRequest by mutableIntStateOf(0)

    private fun consumeUpdateLink(intent: Intent?) {
        if (intent?.action == UpdateAlerts.OPEN_UPDATE) {
            intent.action = Intent.ACTION_MAIN
            updateRequest++
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeUpdateLink(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeUpdateLink(intent)
        UpdateAlerts.schedule(this)
        val store = Store.get(this)
        Reminders.schedule(this)
        androidx.work.WorkManager.getInstance(this).cancelUniqueWork("on-time-monthly-report")
        Cloud.sync(this)
        setContent { OnTimeTheme { App(this, store, updateRequest) } }
    }
}

@Composable
private fun App(activity: FragmentActivity, store: Store, updateRequest: Int) {
    val onboarding = remember { activity.getSharedPreferences("welcome", 0) }
    var welcomed by remember { mutableStateOf(onboarding.getBoolean("done", false)) }
    var page by rememberSaveable { mutableStateOf("Home") }
    var historyDate by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(store) {
        store.pendingCount.collect { count -> if (count > 0) Cloud.sync(activity) }
    }
    val host = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var active by remember { mutableStateOf(false) }
    val run: RunAction = { success, action ->
        if (!active) {
            active = true
            scope.launch {
                val message =
                    try {
                        action()
                        success
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.localizedMessage ?: "Could not complete this action."
                    } finally {
                        active = false
                    }
                if (message.isNotBlank()) scope.launch { host.showSnackbar(message) }
            }
        }
    }
    BackHandler(enabled = welcomed && page != "Home") { page = "Home" }
    val pages = listOf("Home", "History", "Reports", "Profile")
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(host) },
        topBar = { if (welcomed) AvailableUpdateNotice(activity, updateRequest) },
        bottomBar = {
            if (welcomed)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    pages.forEachIndexed { i, label ->
                        NavigationBarItem(
                            page == label,
                            { historyDate = null; page = label },
                            icon = { NavIcon(i, page == label) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Blue,
                                selectedTextColor = Ink,
                                unselectedIconColor = Muted,
                                unselectedTextColor = Muted,
                                indicatorColor = PaleBlue,
                            ),
                        )
                    }
                }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (!welcomed) {
                Column(
                    Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    BrandHeader()
                    SkylineHeader("Welcome to ON TIME", "Personal Attendance & Punch Tracker")
                    val enter = {
                        onboarding.edit().putBoolean("done", true).apply()
                        welcomed = true
                    }
                    Section("Your account") { SignInForm(activity, enter) }
                    OutlinedButton(onClick = enter, modifier = Modifier.fillMaxWidth()) {
                        Text("Use on this device")
                    }
                }
            } else {
                val settings by store.settings.collectAsState(initial = emptyMap())
                val zone =
                    remember(settings["timezone"]) {
                        runCatching { ZoneId.of(settings["timezone"] ?: "Asia/Kolkata") }
                            .getOrDefault(ZoneId.of("Asia/Kolkata"))
                    }
                when (page) {
                    "Home" -> Dashboard(activity, store, settings, zone, active, run) { date ->
                        historyDate = date
                        page = "History"
                    }
                    "History" -> History(store, settings, zone, run, historyDate)
                    "Reports" -> ReportsScreen(store)
                    else -> ProfileScreen(activity, store, settings, run)
                }
            }
        }
    }
}

@Composable
private fun NavIcon(index: Int, selected: Boolean) {
    val c = if (selected) Blue else Muted
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24
        fun line(ax: Int, ay: Int, bx: Int, by: Int) =
            drawLine(c, Offset(ax * u, ay * u), Offset(bx * u, by * u), 1.8f * u)
        when (index) {
            0 -> {
                line(2, 11, 12, 3)
                line(12, 3, 22, 11)
                line(5, 10, 5, 21)
                line(5, 21, 19, 21)
                line(19, 21, 19, 10)
            }
            1 -> {
                drawCircle(c, 9 * u, style = Stroke(1.8f * u))
                line(12, 6, 12, 12)
                line(12, 12, 17, 15)
            }
            2 -> {
                line(3, 21, 21, 21)
                line(6, 18, 6, 12)
                line(12, 18, 12, 4)
                line(18, 18, 18, 8)
            }
            else -> {
                drawCircle(c, 4 * u, Offset(12 * u, 7 * u), style = Stroke(1.8f * u))
                val p =
                    Path().apply {
                        moveTo(3 * u, 21 * u)
                        cubicTo(4 * u, 10 * u, 20 * u, 10 * u, 21 * u, 21 * u)
                    }
                drawPath(p, c, style = Stroke(1.8f * u))
            }
        }
    }
}
