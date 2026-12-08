package dev.ontime.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Home
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material.icons.outlined.Person
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.Alignment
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
import androidx.lifecycle.lifecycleScope
import dev.ontime.cloud.Cloud
import dev.ontime.data.*
import dev.ontime.device.AvailableUpdateNotice
import dev.ontime.device.UpdateAlerts
import dev.ontime.device.Updater
import dev.ontime.device.RequiredUpdateScreen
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

    @Suppress("DEPRECATION")
    private fun applyWindowColors(background: Int, light: Boolean) {
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(background))
        val supportsLightNavigation = Build.VERSION.SDK_INT >= 27
        if (Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = background
            window.navigationBarColor = if (supportsLightNavigation) background else DarkPalette.paper.toArgb()
        }
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light && supportsLightNavigation
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeShortcut(intent)
        UpdateAlerts.schedule(this)
        dev.ontime.device.HolidayReviewWorker.schedule(this)
        androidx.work.WorkManager.getInstance(this).cancelUniqueWork("on-time-monthly-report")
        Cloud.sync(this)
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            dev.ontime.reports.removeExpiredSharedReports(applicationContext)
        }
        setContent {
            val generation by Cloud.localLedgerSession.collectAsState()
            key(generation) {
                val loaded by produceState<Result<Store>?>(null) {
                    value = try {
                        Result.success(Store.get(this@MainActivity))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
                val selected = loaded?.getOrNull()
                if (selected == null) {
                    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        if (loaded == null) CircularProgressIndicator()
                        else Text("ON TIME could not open this profile. Restart the app to retry.")
                    }
                } else {
                    val settings by selected.settings.collectAsState(initial = emptyMap())
                    OnTimeTheme(dynamicColors = settings["dynamicColors"] == "true", appearance = settings["appearance"]) {
                        val background = Paper.toArgb()
                        val lightBars = Paper.luminance() > .5f
                        SideEffect { applyWindowColors(background, lightBars) }
                        App(this, selected, settings, updateRequest, punchRequest, noticeForeground, noticeOpen)
                    }
                }
            }
        }
    }
}

@Composable
private fun App(activity: FragmentActivity, store: Store, settings: Map<String, String>, updateRequest: Int, punchRequest: Int, noticeForeground: Boolean, noticeOpen: Int) {
    val onboarding = remember { activity.getSharedPreferences("welcome", 0) }
    var welcomeAcknowledged by remember {
        mutableStateOf(onboarding.getBoolean("intro_acknowledged", onboarding.getBoolean("done", false)))
    }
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
    val updatePrefs = remember(activity) { Updater.preferences(activity) }
    var required by remember(activity) { mutableStateOf(Updater.required(activity)) }
    DisposableEffect(updatePrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == Updater.REQUIRED) required = Updater.required(activity)
        }
        updatePrefs.registerOnSharedPreferenceChangeListener(listener)
        required = Updater.required(activity)
        onDispose { updatePrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    required?.let { release ->
        Scaffold(snackbarHost = { SnackbarHost(host) }, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { padding ->
            Box(Modifier.padding(padding)) { RequiredUpdateScreen(release, store, run) }
        }
        return
    }
    if (!NotificationPermissionGate(activity)) return
    DailyNotice(activity, noticeForeground, noticeOpen, welcomed && page == "Home" && !active)
    BackHandler(enabled = welcomeAcknowledged && welcomed && page != "Home") { page = "Home" }
    val tabState = rememberSaveableStateHolder()
    val pages = listOf("Home", "History", "Reports", "Profile")
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(host) },
        topBar = { AvailableUpdateNotice(activity, updateRequest) },
        bottomBar = {
            if (welcomed)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    pages.forEachIndexed { i, label ->
                        NavigationBarItem(
                            page == label,
                            { historyDate = null; page = label },
                            icon = {
                                val icon = when (i) {
                                    0 -> Icons.Outlined.Home
                                    1 -> Icons.Outlined.DateRange
                                    3 -> Icons.Outlined.Person
                                    else -> null
                                }
                                if (icon == null) {
                                    val tint = LocalContentColor.current
                                    Canvas(Modifier.size(24.dp)) {
                                        listOf(.34f, .55f, .78f).forEachIndexed { index, height ->
                                            val x = size.width * (.22f + index * .28f)
                                            drawLine(tint, Offset(x, size.height * (1f - height)),
                                                Offset(x, size.height * .88f), 2.5.dp.toPx(), StrokeCap.Round)
                                        }
                                    }
                                } else Icon(icon, contentDescription = null)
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
            if (!welcomeAcknowledged) {
                WelcomeScreen {
                    onboarding.edit().putBoolean("intro_acknowledged", true).apply()
                    welcomeAcknowledged = true
                }
            } else if (!welcomed) {
                Column(
                    Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    BrandHeader()
                    ScreenHeading("Welcome to ON TIME", "Personal attendance and punch tracker")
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
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                        when (target) {
                            "Home" -> Dashboard(activity, store, settings, zone, active, run, openProfile = { page = "Profile" }) { date ->
                                historyDate = date
                                page = "History"
                            }
                            "History" -> History(store, settings, zone, run, historyDate, isCurrent = page == "History") { historyDate = null }
                            "Reports" -> ReportsScreen(store)
                            else -> ProfileScreen(activity, store, settings, run, isCurrent = page == "Profile")
                        }
                        }
                        }
                    }
                }
            }
        }
    }
}
