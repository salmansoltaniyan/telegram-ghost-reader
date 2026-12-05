package com.salman.telegramreader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Dialog for checking, downloading and installing an update. */
@Composable
fun UpdateDialog(onClose: () -> Unit) {
    val state by Updater.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val close = {
        if (state !is Updater.State.Available && state !is Updater.State.Downloading) Updater.reset()
        onClose()
    }

    when (val s = state) {
        Updater.State.Idle -> Unit

        Updater.State.Checking -> AlertDialog(
            onDismissRequest = close,
            confirmButton = {},
            title = { Text("Checking for updates") },
            text = { CircularProgressIndicator() },
        )

        Updater.State.UpToDate -> AlertDialog(
            onDismissRequest = close,
            confirmButton = { TextButton(onClick = close) { Text("OK") } },
            title = { Text("Up to date") },
            text = { Text("You are running the latest version (${BuildConfig.VERSION_NAME}).") },
        )

        is Updater.State.Available -> AlertDialog(
            onDismissRequest = close,
            confirmButton = {
                TextButton(onClick = { scope.launch { Updater.downloadAndInstall(context, s.release) } }) {
                    Text("Download & install")
                }
            },
            dismissButton = { TextButton(onClick = close) { Text("Later") } },
            title = { Text("New version: ${s.release.name}") },
            text = {
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    Text("Current version: ${BuildConfig.VERSION_NAME}")
                    if (s.release.notes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(s.release.notes)
                    }
                }
            },
        )

        is Updater.State.Downloading -> AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Downloading…") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(s.progress * 100).toInt()}%")
                }
            },
        )

        is Updater.State.Failed -> AlertDialog(
            onDismissRequest = close,
            confirmButton = { TextButton(onClick = close) { Text("OK") } },
            title = { Text("Error") },
            text = { Text(s.message) },
        )
    }
}
