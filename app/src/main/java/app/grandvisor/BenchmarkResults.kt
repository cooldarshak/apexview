package app.grandvisor

import android.content.Context
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun BenchmarkResultsButton() {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("View benchmark results") }
    if (open) BenchmarkResults { open = false }
}

private fun playbackResult(context: Context): String {
    val file = AtomicFile(File(context.filesDir,"a23-last.json"))
    if (!file.baseFile.exists()) return "No saved player comparison"
    return file.openRead().use { stream ->
        require(stream.channel.size() in 1..(8L*1024*1024))
        BenchmarkSummary.player(JSONObject(stream.bufferedReader().readText()))
    }
}

@Composable
private fun BenchmarkResults(close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var campaign by remember { mutableStateOf("Loading…") }
    var replay by remember { mutableStateOf("Loading…") }
    var pilot by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(context) {
        campaign = withContext(Dispatchers.IO) {
            runCatching { PlanA22Zip.readLast(context)?.let(BenchmarkSummary::campaign) }
                .getOrNull() ?: "No readable saved benchmark"
        }
        replay = withContext(Dispatchers.IO) {
            runCatching { playbackResult(context) }.getOrDefault("Unable to read saved comparison")
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            pilot = "Reading Pilot ZIP…"
            pilot = withContext(Dispatchers.IO) {
                runCatching {
                    require(uri.scheme == "content")
                    checkNotNull(context.contentResolver.openInputStream(uri)).use(BenchmarkSummary::pilot)
                }.getOrDefault("Unable to read a Player Pilot report from this file")
            }
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Benchmark results") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Local test results only. Physical playback is unverified.", style = Type.footnote)
                Text("Complete or remaining tests", Modifier.padding(top = 12.dp), style = Type.title2)
                Text(campaign)
                Text("Media3 and Rust NDK", Modifier.padding(top = 12.dp), style = Type.title2)
                Text(replay)
                Text("Standalone Player Pilot", Modifier.padding(top = 12.dp), style = Type.title2)
                Text(pilot ?: "Synthetic clips are separate from real replay tests.")
                TextButton(onClick = {
                    picker.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                }) { Text("Open Player Pilot ZIP") }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Close") } }
    )
}
