package dev.ontime.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import dev.ontime.cloud.Cloud
import dev.ontime.data.*
import dev.ontime.device.AvailableUpdateNotice
import dev.ontime.device.UpdateAlerts
import dev.ontime.device.Reminders
import dev.ontime.device.PunchTile
import dev.ontime.reports.ReportsScreen
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

typealias RunAction = (String, suspend () -> Unit) -> Unit

class MainActivity : FragmentActivity() {
    private var updateRequest by mutableIntStateOf(0)
    private var punchRequest by mutableIntStateOf(0)
    private var noticeForeground by mutableStateOf(false)
    private var noticeOpen by mutableIntStateOf(0)

    override fun onStart() {
        super.onStart()
        noticeOpen++
        noticeForeground = true
    }

    override fun onStop() {
        noticeForeground = false
        super.onStop()
    }

    private fun consumeShortcut(intent: Intent?) {
        if (intent?.action == PunchTile.OPEN_PUNCH) {
            intent.action = Intent.ACTION_MAIN
            punchRequest++
        }
        if (intent?.action == UpdateAlerts.OPEN_UPDATE) {
            intent.action = Intent.ACTION_MAIN
            updateRequest++
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeShortcut(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeShortcut(intent)
        UpdateAlerts.schedule(this)
        dev.ontime.device.HolidayReviewWorker.schedule(this)
        val store = Store.get(this)
        Reminders.schedule(this)
        androidx.work.WorkManager.getInstance(this).cancelUniqueWork("on-time-monthly-report")
        Cloud.sync(this)
        setContent {
            val settings by store.settings.collectAsState(initial = emptyMap())
            OnTimeTheme(dynamicColors = settings["dynamicColors"] == "true") {
                val background = Paper.toArgb()
                SideEffect { window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(background)) }
                App(this, store, settings, updateRequest, punchRequest, noticeForeground, noticeOpen)
            }
        }
    }
}

@Composable
private fun App(activity: FragmentActivity, store: Store, settings: Map<String, String>, updateRequest: Int, punchRequest: Int, noticeForeground: Boolean, noticeOpen: Int) {
    val onboarding = remember { activity.getSharedPreferences("welcome", 0) }
    var welcomed by remember { mutableStateOf(onboarding.getBoolean("done", false)) }
    var page by rememberSaveable { mutableStateOf("Home") }
    var historyDate by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(punchRequest) {
        if (punchRequest > 0) page = "Home"
    }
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
    DailyNotice(activity, noticeForeground, noticeOpen, welcomed && page == "Home" && !active)
    BackHandler(enabled = welcomed && page != "Home") { page = "Home" }
    val tabState = rememberSaveableStateHolder()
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
                            icon = {
                                val icon = when (i) {
                                    0 -> Icons.Filled.Home
                                    1 -> Icons.Filled.DateRange
                                    2 -> Icons.AutoMirrored.Filled.List
                                    else -> Icons.Filled.Person
                                }
                                Icon(icon, contentDescription = null)
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = Ink,
                                unselectedIconColor = Muted,
                                unselectedTextColor = Muted,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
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
                val zone = remember(settings["timezone"]) {
                    runCatching { ZoneId.of(settings["timezone"] ?: "Asia/Kolkata") }
                        .getOrDefault(ZoneId.of("Asia/Kolkata"))
                }
                Crossfade(page, label = "App tab") { target ->
                    tabState.SaveableStateProvider(target) {
                        when (target) {
                            "Home" -> Dashboard(activity, store, settings, zone, active, run) { date ->
                                historyDate = date
                                page = "History"
                            }
                            "History" -> History(store, settings, zone, run, historyDate) { historyDate = null }
                            "Reports" -> ReportsScreen(store)
                            else -> ProfileScreen(activity, store, settings, run)
                        }
                    }
                }
            }
        }
    }
}
