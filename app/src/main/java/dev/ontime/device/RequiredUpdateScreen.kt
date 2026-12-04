package dev.ontime.device

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.ontime.BuildConfig
import dev.ontime.cloud.Cloud
import dev.ontime.data.Store
import dev.ontime.ui.BackupControls
import dev.ontime.ui.BrandHeader
import dev.ontime.ui.Detail
import dev.ontime.ui.RunAction
import dev.ontime.ui.ScreenHeading
import dev.ontime.ui.Section
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
internal fun RequiredUpdateScreen(release: Release, store: Store, run: RunAction) {
    BackHandler { }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending by store.pendingCount.collectAsState(initial = 0)
    var progress by remember(release.tag) { mutableStateOf<Float?>(null) }
    var message by rememberSaveable(release.tag) { mutableStateOf("") }
    var failed by rememberSaveable(release.tag) { mutableStateOf(false) }
    var recovery by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BrandHeader()
        ScreenHeading("Update required", "Install the signed update to continue using attendance.")
        Section("ON TIME ${release.tag.removePrefix("v")}") {
            Detail("Installed version", BuildConfig.VERSION_NAME)
            Detail("Latest available version", release.tag.removePrefix("v"))
            if (release.bytes > 0) Detail("Download size", android.text.format.Formatter.formatFileSize(context, release.bytes))
            if (release.notes.isNotBlank()) Text(release.notes)
            progress?.let { fraction ->
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                Text("Download ${NumberFormat.getPercentInstance().format(fraction)}")
            }
            if (message.isNotBlank()) Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Button(
                enabled = progress == null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    progress = 0f
                    failed = false
                    message = "Preparing the signed update…"
                    Cloud.sync(context)
                    scope.launch {
                        try {
                            val apk = Updater.download(context, release) { fraction -> progress = fraction }
                            message = if (Updater.install(context, apk)) {
                                "Confirm installation in Android. If you cancel, you can try again here."
                            } else {
                                "Allow installs from ON TIME, then tap Update now again."
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failed = true
                            message = "${e.localizedMessage ?: "Update download failed."} Check your internet connection and retry."
                        } finally {
                            progress = null
                        }
                    }
                },
            ) { Text(if (failed) "Retry update" else "Update now") }
            TextButton(onClick = {
                message = runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.page)))
                }.exceptionOrNull()?.localizedMessage.orEmpty()
            }) { Text("Open verified GitHub release") }
        }
        Section("Attendance data") {
            if (pending > 0) Detail("Pending sync", pending.toString())
            TextButton(onClick = {
                Cloud.sync(context)
                message = "Cloud sync requested"
            }) { Text("Sync pending changes") }
            TextButton(onClick = { recovery = !recovery }) {
                Text(if (recovery) "Hide backup and recovery" else "Backup and recovery")
            }
            if (recovery) BackupControls(store, run)
        }
    }
}
