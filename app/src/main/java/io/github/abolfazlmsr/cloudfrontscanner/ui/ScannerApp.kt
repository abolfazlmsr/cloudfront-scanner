package io.github.abolfazlmsr.cloudfrontscanner.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.abolfazlmsr.cloudfrontscanner.core.Export
import io.github.abolfazlmsr.cloudfrontscanner.core.Grade
import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.ScanMode

private val Accent = Color(0xFFF6821F)
private val Accent2 = Color(0xFF2E7CF6)

@Composable
fun ScannerApp(viewModel: ScannerViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val strings = if (state.settings.language == "fa") FaStrings else EnStrings
    val dark = when (state.settings.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val colors = if (dark) darkColorScheme(
        primary = Accent, secondary = Accent2,
        background = Color(0xFF0E1116), surface = Color(0xFF171C24),
        surfaceVariant = Color(0xFF202833),
    ) else lightColorScheme(
        primary = Color(0xFFD96C06), secondary = Accent2,
        background = Color(0xFFF6F7F9), surface = Color.White,
    )
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalLayoutDirection provides
                if (state.settings.language == "fa") LayoutDirection.Rtl
                else LayoutDirection.Ltr
        ) {
            MainScaffold(state, strings, viewModel)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(state: UiState, s: Strings, vm: ScannerViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Cloud, contentDescription = null, tint = Accent)
                        Spacer(Modifier.width(8.dp))
                        Text(s.appName, fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = s.settings)
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Filled.Radar, contentDescription = s.scan) },
                    label = { Text(s.scan) },
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Filled.List, contentDescription = s.ranges) },
                    label = { Text(s.ranges) },
                )
                NavigationBarItem(
                    selected = tab == 2, onClick = { tab = 2 },
                    icon = { Icon(Icons.Filled.VpnKey, contentDescription = s.stage2) },
                    label = { Text(s.stage2) },
                )
                NavigationBarItem(
                    selected = tab == 3, onClick = { tab = 3 },
                    icon = { Icon(Icons.Filled.CheckCircle, contentDescription = s.results) },
                    label = { Text(s.results) },
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            when (tab) {
                0 -> ScanTab(state, s, vm)
                1 -> RangesTab(state, s, vm)
                2 -> Stage2Tab(state, s, vm)
                else -> ResultsTab(state, s, vm)
            }
        }
    }
    if (showSettings) {
        SettingsDialog(state, s, vm) { showSettings = false }
    }
}

@Composable
private fun HeaderCard(state: UiState, s: Strings) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            Modifier
                .background(Brush.horizontalGradient(listOf(Accent, Accent2)))
                .padding(18.dp)
        ) {
            Column {
                Text(
                    "${state.candidates.size} ${s.candidates}",
                    color = Color.White, style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "A ${state.gradeA} · B ${state.gradeB} · C ${state.gradeC} · " +
                        "${state.done}/${state.total}",
                    color = Color.White.copy(alpha = 0.92f),
                )
                Spacer(Modifier.height(6.dp))
                Text(s.candidateNote, color = Color.White.copy(alpha = 0.92f),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanTab(state: UiState, s: Strings, vm: ScannerViewModel) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = stream.readBytes()
                    require(bytes.size <= 2_000_000) { "file too large (2 MB max)" }
                    vm.setManualText(String(bytes, Charsets.UTF_8))
                    vm.setUseManual(true)
                }
            }
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HeaderCard(state, s)
        if (state.vpnActive) {
            Card(colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(s.vpnWarning, Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        Text("${s.network}: ${state.networkInfo}" +
            (state.witness?.let { " · ${s.witness}: $it" } ?: ""))
        if (state.hasCheckpoint && !state.scanning) {
            OutlinedButton(onClick = { vm.resumeCheckpoint() }) {
                Text(s.checkpointResume)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val modes = listOf(
                ScanMode.CALM to s.modeCalm, ScanMode.MEDIUM to s.modeMedium,
                ScanMode.FAST to s.modeFast, ScanMode.DEEP to s.modeDeep,
            )
            modes.forEach { (mode, label) ->
                FilterChip(
                    selected = state.mode == mode,
                    onClick = { vm.setMode(mode) },
                    label = { Text(label) },
                )
            }
        }
        Text(
            "${state.mode.totalBudget} IP · ≤${state.mode.perRangeCap}/range · " +
                "${state.mode.concurrency}–${state.mode.maxConcurrency} parallel · " +
                "TCP ${state.mode.tcpTimeoutMs}ms TLS ${state.mode.tlsTimeoutMs}ms " +
                "HTTP ${state.mode.httpTimeoutMs}ms",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = state.settings.probeDomain,
            onValueChange = { value -> vm.updateSettings { it.copy(probeDomain = value.trim()) } },
            label = { Text(s.domain) }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            value = state.settings.probePath,
            onValueChange = { value -> vm.updateSettings { it.copy(probePath = value.trim()) } },
            label = { Text(s.path) }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = state.useManual, onCheckedChange = { vm.setUseManual(it) })
            Spacer(Modifier.width(8.dp))
            Text(s.useManual)
        }
        if (state.useManual) {
            OutlinedTextField(
                value = state.manualText,
                onValueChange = { vm.setManualText(it) },
                label = { Text(s.manual) }, placeholder = { Text(s.manualHint) },
                modifier = Modifier.fillMaxWidth().height(140.dp),
            )
            OutlinedButton(onClick = { fileLauncher.launch(arrayOf("text/*")) }) {
                Text(s.importFile)
            }
        } else {
            Text("${state.selectedRanges.size} ${s.selected} · ${s.ranges}")
            if (state.selectedRanges.isEmpty()) Text(s.emptyRanges)
        }
        if (state.scanning || state.total > 0) {
            LinearProgressIndicator(
                progress = {
                    if (state.total == 0) 0f
                    else state.done.toFloat() / state.total.toFloat()
                },
                modifier = Modifier.fillMaxWidth().height(8.dp),
            )
            Text("${state.done}/${state.total} · ${state.concurrencyNow} parallel")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!state.scanning) {
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        vm.startScan()
                    },
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text(s.start)
                }
            } else {
                if (state.paused) {
                    Button(onClick = { vm.resumeScan() },
                        modifier = Modifier.weight(1f).height(52.dp)) { Text(s.resume) }
                } else {
                    OutlinedButton(onClick = { vm.pauseScan() },
                        modifier = Modifier.weight(1f).height(52.dp)) { Text(s.pause) }
                }
                Button(onClick = { vm.stopScan() },
                    modifier = Modifier.weight(1f).height(52.dp)) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text(s.stop)
                }
            }
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        Text(s.gradeNote, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangesTab(state: UiState, s: Strings, vm: ScannerViewModel) {
    val snapshot = state.snapshot
    Column(Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(s.rangesTitle, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        if (snapshot == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp)); Text(s.loading)
            }
            return@Column
        }
        Text("${s.syncToken}: ${snapshot.syncToken} · ${snapshot.createDate}")
        Text("IPv4 ${snapshot.ipv4Count} · IPv6 ${snapshot.ipv6Count} · " +
            "${state.selectedRanges.size} ${s.selected}")
        Text("${s.source}: ip-ranges.amazonaws.com (service=CLOUDFRONT)",
            style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.updateRanges() }, enabled = !state.updatingRanges) {
                Text(if (state.updatingRanges) s.updating else s.updateRanges)
            }
        }
        state.rangesMessage?.let { Text(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(onClick = { vm.selectRanges { it.isGlobal && !it.ipv6 } },
                label = { Text(s.selectGlobalV4) })
            AssistChip(onClick = { vm.selectRanges { !it.ipv6 } },
                label = { Text(s.selectAllV4) })
            AssistChip(onClick = { vm.selectRanges { !it.isGlobal } },
                label = { Text(s.selectRegional) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(onClick = { vm.selectRanges { it.ipv6 } },
                label = { Text(s.selectV6) })
            AssistChip(onClick = { vm.selectRanges { true } },
                label = { Text(s.selectAll) })
            AssistChip(onClick = { vm.selectRanges { false } },
                label = { Text(s.clearSelection) })
        }
        LazyColumn(Modifier.weight(1f)) {
            items(snapshot.ranges, key = { it.cidr }) { range ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = range.cidr in state.selectedRanges,
                        onCheckedChange = { vm.toggleRange(range.cidr) },
                    )
                    Column {
                        Text(range.cidr, fontFamily = FontFamily.Monospace)
                        Text("${range.region} · ${if (range.ipv6) "IPv6" else "IPv4"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Stage2Tab(state: UiState, s: Strings, vm: ScannerViewModel) {
    val context = LocalContext.current
    var qrText by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(s.stage2, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        Text(s.configNote, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = state.configText,
            onValueChange = { vm.setConfigText(it) },
            label = { Text("VLESS / Trojan") },
            placeholder = { Text(s.configHint) },
            modifier = Modifier.fillMaxWidth().height(110.dp),
            isError = state.configError != null,
            supportingText = {
                state.configError?.let { Text(it) }
                    ?: state.parsedConfig?.let { Text(it.redacted()) }
            },
        )
        Text("${state.candidates.size} ${s.candidates} · ${s.repeats}: ${state.settings.stage2Repeats}")
        if (state.candidates.isEmpty()) Text(s.noCandidates)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { vm.startStage2() },
                enabled = state.parsedConfig != null && !state.stage2Running &&
                    state.candidates.isNotEmpty(),
                modifier = Modifier.weight(1f).height(50.dp),
            ) { Text(s.runStage2) }
            if (state.stage2Running) {
                OutlinedButton(onClick = { vm.stopStage2() },
                    modifier = Modifier.weight(1f).height(50.dp)) { Text(s.stop) }
            }
        }
        if (state.stage2Running) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val sorted = state.stage2Results.values.sortedWith(
                compareByDescending<io.github.abolfazlmsr.cloudfrontscanner.core.Stage2Result> {
                    it.proven
                }.thenBy { it.stats.medianMs ?: Long.MAX_VALUE }
            )
            items(sorted, key = { it.ip }) { result ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(result.ip, fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            Text(
                                when {
                                    result.proven -> s.proven
                                    result.wsUpgradeOk -> s.wsOnly
                                    else -> s.failed
                                },
                                color = when {
                                    result.proven -> Color(0xFF2E9E5B)
                                    result.wsUpgradeOk -> Accent
                                    else -> MaterialTheme.colorScheme.error
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            "${s.success} ${result.stats.successes}/${result.stats.attempts} · " +
                                "${s.latency} ${result.stats.medianMs?.let { "${it}ms" } ?: "-"} · " +
                                "${s.jitter} ${result.stats.jitterMs?.let { "${it}ms" } ?: "-"} · " +
                                "${s.loss} ${result.stats.lossPercent}%",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        result.lastError?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (result.proven && state.parsedConfig != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    copyText(context,
                                        state.parsedConfig.withIp(result.ip).toShareLink())
                                }) { Text(s.copy) }
                                OutlinedButton(onClick = {
                                    shareText(context,
                                        state.parsedConfig.withIp(result.ip).toShareLink())
                                }) { Text(s.share) }
                                IconButton(onClick = {
                                    qrText = state.parsedConfig.withIp(result.ip).toShareLink()
                                }) { Icon(Icons.Filled.QrCode, contentDescription = "QR") }
                            }
                        }
                    }
                }
            }
        }
    }
    qrText?.let { text -> QrDialog(text) { qrText = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultsTab(state: UiState, s: Strings, vm: ScannerViewModel) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf<Grade?>(null) }
    var sortByLatency by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<Pair<String, String>?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingSave?.second
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(content.toByteArray(Charsets.UTF_8))
                }
            }
        }
        pendingSave = null
    }
    val shown = remember(state.results, filter, sortByLatency) {
        val filtered = if (filter == null) state.results
        else state.results.filter { it.grade == filter }
        if (sortByLatency) filtered.sortedBy { it.totalMs ?: Long.MAX_VALUE }
        else filtered.sortedByDescending { it.score }
    }
    Column(Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HeaderCard(state, s)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = filter == null, onClick = { filter = null },
                label = { Text(s.filterAll) })
            listOf(Grade.A, Grade.B, Grade.C, Grade.REJECTED).forEach { grade ->
                FilterChip(selected = filter == grade, onClick = { filter = grade },
                    label = { Text(grade.name) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = !sortByLatency, onClick = { sortByLatency = false },
                label = { Text(s.sortScore) })
            FilterChip(selected = sortByLatency, onClick = { sortByLatency = true },
                label = { Text(s.sortLatency) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val candidates = state.candidates.sortedByDescending { it.score }
            AssistChip(onClick = {
                pendingSave = "cloudfront-ips.txt" to Export.txt(candidates)
                saveLauncher.launch("cloudfront-ips.txt")
            }, label = { Text("${s.save} ${s.exportTxt}") })
            AssistChip(onClick = {
                pendingSave = "cloudfront-results.csv" to Export.csv(shown)
                saveLauncher.launch("cloudfront-results.csv")
            }, label = { Text(s.exportCsv) })
            AssistChip(onClick = {
                pendingSave = "cloudfront-results.json" to Export.json(shown)
                saveLauncher.launch("cloudfront-results.json")
            }, label = { Text(s.exportJson) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(onClick = {
                shareText(context, Export.txt(state.candidates))
            }, label = { Text("${s.share} ${s.exportTxt}") })
            if (state.parsedConfig != null) {
                AssistChip(onClick = {
                    val provenIps = state.stage2Results.values.filter { it.proven }
                        .map { it.ip }
                    val ips = provenIps.ifEmpty { state.candidates.map { it.ip } }
                    pendingSave = "cloudfront-configs.txt" to
                        Export.configs(state.parsedConfig, ips)
                    saveLauncher.launch("cloudfront-configs.txt")
                }, label = { Text(s.exportConfigs) })
            }
        }
        if (shown.isEmpty()) {
            Text(s.noResults)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.ip + it.checkedAtMillis }) { result ->
                ResultCard(result, s, context)
            }
            if (state.sessions.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text(s.history, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                }
                items(state.sessions, key = { it.id }) { session ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("#${session.id} · ${session.mode} · ${session.status}")
                                Text("${session.done}/${session.total} · " +
                                    "${session.candidates} ${s.candidates} · ${session.domain}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { vm.loadSession(session.id) }) {
                                Text(s.results)
                            }
                            IconButton(onClick = { vm.deleteSession(session.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "delete")
                            }
                        }
                    }
                }
            }
            if (state.logs.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text(s.logs, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    Text(
                        state.logs.takeLast(40).joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultCard(result: ProbeResult, s: Strings, context: Context) {
    val gradeColor = when (result.grade) {
        Grade.A -> Color(0xFF2E9E5B)
        Grade.B -> Accent2
        Grade.C -> Accent
        Grade.REJECTED -> MaterialTheme.colorScheme.error
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(result.ip, fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${result.grade.name} · ${s.score} ${result.score}",
                    color = gradeColor, fontWeight = FontWeight.Bold)
                IconButton(onClick = { copyText(context, result.ip) }) {
                    Icon(Icons.Filled.Share, contentDescription = s.copy)
                }
            }
            Text(
                "${result.region} · ${result.cidr} · HTTP ${result.httpStatus ?: "-"} · " +
                    "${result.cfPop ?: "-"}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "TCP ${result.tcpMs?.let { "${it}ms" } ?: "-"} · " +
                    "TLS ${result.tlsMs?.let { "${it}ms" } ?: "-"} · " +
                    "TTFB ${result.ttfbMs?.let { "${it}ms" } ?: "-"} · " +
                    "${s.latency} ${result.totalMs?.let { "${it}ms" } ?: "-"}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                listOfNotNull(
                    result.alpn, result.tlsVersion, result.xCache, result.server,
                    if (result.grade == Grade.REJECTED) result.reason.name else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDialog(state: UiState, s: Strings, vm: ScannerViewModel, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(s.settings) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(s.language, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.settings.language == "fa",
                        onClick = { vm.updateSettings { it.copy(language = "fa") } },
                        label = { Text("فارسی") })
                    FilterChip(selected = state.settings.language == "en",
                        onClick = { vm.updateSettings { it.copy(language = "en") } },
                        label = { Text("English") })
                }
                Text(s.theme, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to s.themeSystem, "dark" to s.themeDark,
                        "light" to s.themeLight).forEach { (value, label) ->
                        FilterChip(selected = state.settings.theme == value,
                            onClick = { vm.updateSettings { it.copy(theme = value) } },
                            label = { Text(label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.autoUpdate, Modifier.weight(1f))
                    Switch(checked = state.settings.autoUpdateRanges,
                        onCheckedChange = { v ->
                            vm.updateSettings { it.copy(autoUpdateRanges = v) }
                        })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.witnessToggle, Modifier.weight(1f))
                    Switch(checked = state.settings.witnessEnabled,
                        onCheckedChange = { v ->
                            vm.updateSettings { it.copy(witnessEnabled = v) }
                        })
                }
                Text("${s.repeats}: ${state.settings.stage2Repeats}",
                    fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (3..6).forEach { n ->
                        FilterChip(selected = state.settings.stage2Repeats == n,
                            onClick = { vm.updateSettings { it.copy(stage2Repeats = n) } },
                            label = { Text(n.toString()) })
                    }
                }
                OutlinedTextField(
                    value = state.settings.seed.toString(),
                    onValueChange = { value ->
                        value.toLongOrNull()?.let { seed ->
                            vm.updateSettings { it.copy(seed = seed) }
                        }
                    },
                    label = { Text(s.seed) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                HorizontalDivider()
                Text(s.about, fontWeight = FontWeight.Bold)
                Text(s.aboutText, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("OK") }
        },
    )
}

@Composable
private fun QrDialog(text: String, onClose: () -> Unit) {
    val bitmap = remember(text) { makeQr(text) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("QR") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (bitmap != null) {
                    Image(bitmap.asImageBitmap(), contentDescription = "QR",
                        Modifier.size(260.dp))
                }
                Text(text, style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } },
    )
}

private fun makeQr(text: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 640, 640)
    val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.RGB_565)
    for (x in 0 until 640) {
        for (y in 0 until 640) {
            bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK
            else android.graphics.Color.WHITE)
        }
    }
    bitmap
}.getOrNull()

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("cloudfront-scanner", text))
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, null))
}
