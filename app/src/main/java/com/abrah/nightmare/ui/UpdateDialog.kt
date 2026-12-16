package com.abrah.nightmare.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.R
import com.abrah.nightmare.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ The "a new version exists" card (the user, 2026-12-09: *"有新版本弹出卡片提示的时候并非强制更新，
 * 有跳过和更新两个选择，要在弹出的卡片里写出新版本更新了什么"*).
 *
 * ⚠⚠ NOT forced: [onDismiss] is the "skip" button, a tap outside the card and the back key all close
 * it and nothing about the running app changes. "Update" downloads through the mirror list and hands
 * the APK to the system installer — which asks for itself; this card never installs anything silently.
 * ⚠ The download is cancellable: skipping while it runs sets the flag [UpdateChecker.download] polls.
 */
@Composable
fun UpdateDialog(release: UpdateChecker.Release, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val cancel = remember { AtomicBoolean(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var savedTo by remember { mutableStateOf<String?>(null) }
    val canDownload = !release.apkUrl.isNullOrBlank() && release.apkBytes > 0L
    val busy = progress != null

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.update_title, release.tag)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.update_current, UpdateChecker.current()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(stringResource(R.string.update_notes), style = MaterialTheme.typography.titleSmall)
                Box(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        text = release.notes.ifBlank { stringResource(R.string.update_notes_none) },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                progress?.let { p ->
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = stringResource(R.string.update_downloading, (p * 100).toInt()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                failure?.let { msg ->
                    Text(
                        text = stringResource(R.string.update_download_failed) + msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                savedTo?.let { where ->
                    Text(
                        text = stringResource(R.string.update_saved_to, where),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!canDownload) {
                    Text(
                        text = stringResource(R.string.update_no_apk),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    if (!canDownload) {
                        UpdateChecker.openPage(ctx, release.pageUrl)
                        onDismiss()
                        return@TextButton
                    }
                    failure = null
                    cancel.set(false)
                    progress = 0f
                    job = scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                UpdateChecker.download(
                                    ctx,
                                    release,
                                    { p -> progress = p.fraction },
                                    { cancel.get() },
                                )
                            }
                        }
                        progress = null
                        result.fold(
                            onSuccess = { apk ->
                                // ⚠ The path is shown so the person knows where the
                                // package landed — that was the whole point of the
                                // change: the package used to vanish somewhere.
                                savedTo = apk.path
                                // ⚠⚠ The install may have to PUT THE PACKAGE BACK
                                // (a copy of tens of megabytes), so it is not done
                                // on the main thread — a long copy there is an ANR,
                                // and the repair is exactly the case where the
                                // copy is long.
                                val opened = runCatching {
                                    withContext(Dispatchers.IO) { UpdateChecker.install(ctx, apk) }
                                }
                                if (opened.isSuccess) onDismiss()
                                else failure = opened.exceptionOrNull()?.message
                            },
                            onFailure = { e -> failure = e.message ?: e.toString() },
                        )
                    }
                },
            ) {
                Text(stringResource(if (canDownload) R.string.update_update else R.string.update_open_page))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    cancel.set(true)
                    job?.cancel()
                    onDismiss()
                },
            ) {
                Text(stringResource(R.string.update_skip))
            }
        },
    )
}
