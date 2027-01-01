package io.github.abolfazlmsr.cloudfrontscanner.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.abolfazlmsr.cloudfrontscanner.core.AdaptiveConcurrency
import io.github.abolfazlmsr.cloudfrontscanner.core.Grade
import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.ProxyConfig
import io.github.abolfazlmsr.cloudfrontscanner.core.RangesSnapshot
import io.github.abolfazlmsr.cloudfrontscanner.core.RejectReason
import io.github.abolfazlmsr.cloudfrontscanner.core.SampleTarget
import io.github.abolfazlmsr.cloudfrontscanner.core.Sampler
import io.github.abolfazlmsr.cloudfrontscanner.core.ScanMode
import io.github.abolfazlmsr.cloudfrontscanner.core.Stage2Result
import io.github.abolfazlmsr.cloudfrontscanner.data.AppSettings
import io.github.abolfazlmsr.cloudfrontscanner.data.RangesRepository
import io.github.abolfazlmsr.cloudfrontscanner.data.ResultEntity
import io.github.abolfazlmsr.cloudfrontscanner.data.ScanDatabase
import io.github.abolfazlmsr.cloudfrontscanner.data.SessionEntity
import io.github.abolfazlmsr.cloudfrontscanner.data.SettingsStore
import io.github.abolfazlmsr.cloudfrontscanner.net.Stage1Probe
import io.github.abolfazlmsr.cloudfrontscanner.net.Stage2Probe
import io.github.abolfazlmsr.cloudfrontscanner.service.ScanControl
import io.github.abolfazlmsr.cloudfrontscanner.service.ScanService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

data class UiState(
    val settings: AppSettings = AppSettings(),
    val snapshot: RangesSnapshot? = null,
    val rangesMessage: String? = null,
    val updatingRanges: Boolean = false,
    val selectedRanges: Set<String> = emptySet(),
    val mode: ScanMode = ScanMode.MEDIUM,
    val manualText: String = "",
    val useManual: Boolean = false,
    val scanning: Boolean = false,
    val paused: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val results: List<ProbeResult> = emptyList(),
    val concurrencyNow: Int = 0,
    val witness: String? = null,
    val networkInfo: String = "",
    val vpnActive: Boolean = false,
    val configText: String = "",
    val configError: String? = null,
    val parsedConfig: ProxyConfig? = null,
    val stage2Running: Boolean = false,
    val stage2Results: Map<String, Stage2Result> = emptyMap(),
    val sessions: List<SessionEntity> = emptyList(),
    val hasCheckpoint: Boolean = false,
    val logs: List<String> = emptyList(),
    val error: String? = null,
) {
    val candidates: List<ProbeResult> get() = results.filter { it.isCandidate }
    val gradeA: Int get() = results.count { it.grade == Grade.A }
    val gradeB: Int get() = results.count { it.grade == Grade.B }
    val gradeC: Int get() = results.count { it.grade == Grade.C }
}

class ScannerViewModel(application: Application) : AndroidViewModel(application),
    ScanControl.Listener {

    private val appContext: Context = application.applicationContext
    private val settingsStore = SettingsStore(appContext)
    private val rangesRepository = RangesRepository(appContext, settingsStore)
    private val dao = ScanDatabase.get(appContext).dao()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var stage2Job: Job? = null
    @Volatile private var pauseRequested = false
    private var currentSessionId: Long = 0
    private var remainingTargets: List<SampleTarget> = emptyList()
    private val connectivity =
        appContext.getSystemService(ConnectivityManager::class.java)

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            log("network lost")
            if (_state.value.scanning && !_state.value.paused) {
                pauseScan(auto = true)
            }
            refreshNetworkInfo()
        }
        override fun onAvailable(network: Network) {
            log("network available")
            refreshNetworkInfo()
        }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            refreshNetworkInfo()
        }
    }

    init {
        ScanControl.listener = this
        viewModelScope.launch {
            settingsStore.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            dao.sessions().collect { sessions ->
                _state.update { it.copy(sessions = sessions) }
            }
        }
        viewModelScope.launch {
            try {
                val snapshot = rangesRepository.load()
                _state.update {
                    it.copy(
                        snapshot = snapshot,
                        selectedRanges = snapshot.ranges
                            .filter { r -> r.isGlobal && !r.ipv6 }
                            .map { r -> r.cidr }.toSet(),
                    )
                }
                log("ranges loaded syncToken=${snapshot.syncToken} v4=${snapshot.ipv4Count} v6=${snapshot.ipv6Count}")
                val checkpoint = settingsStore.checkpoint()
                _state.update { it.copy(hasCheckpoint = !checkpoint.isNullOrBlank()) }
                if (settingsStore.settings.first().autoUpdateRanges) {
                    val age = System.currentTimeMillis() - snapshot.fetchedAtMillis
                    if (snapshot.fetchedAtMillis == 0L || age > 24 * 3600_000L) {
                        updateRanges(silent = true)
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
        refreshNetworkInfo()
        runCatching {
            connectivity.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                networkCallback,
            )
        }
    }

    override fun onCleared() {
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
        if (ScanControl.listener === this) ScanControl.listener = null
        super.onCleared()
    }

    // --- settings ---------------------------------------------------------
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsStore.update(transform) }
    }

    fun setMode(mode: ScanMode) = _state.update { it.copy(mode = mode) }
    fun setManualText(text: String) = _state.update { it.copy(manualText = text) }
    fun setUseManual(value: Boolean) = _state.update { it.copy(useManual = value) }

    fun toggleRange(cidr: String) = _state.update {
        val selected = it.selectedRanges.toMutableSet()
        if (!selected.add(cidr)) selected.remove(cidr)
        it.copy(selectedRanges = selected)
    }

    fun selectRanges(filter: (io.github.abolfazlmsr.cloudfrontscanner.core.IpRange) -> Boolean) {
        val snapshot = _state.value.snapshot ?: return
        _state.update {
            it.copy(selectedRanges = snapshot.ranges.filter(filter).map { r -> r.cidr }.toSet())
        }
    }

    fun updateRanges(silent: Boolean = false) {
        val current = _state.value.snapshot ?: return
        if (_state.value.updatingRanges) return
        _state.update { it.copy(updatingRanges = true) }
        viewModelScope.launch {
            when (val result = rangesRepository.update(current)) {
                is RangesRepository.UpdateResult.Updated -> {
                    _state.update {
                        it.copy(
                            snapshot = result.snapshot, updatingRanges = false,
                            rangesMessage = "updated:${result.snapshot.syncToken}",
                            selectedRanges = it.selectedRanges.intersect(
                                result.snapshot.ranges.map { r -> r.cidr }.toSet()
                            ).ifEmpty {
                                result.snapshot.ranges.filter { r -> r.isGlobal && !r.ipv6 }
                                    .map { r -> r.cidr }.toSet()
                            },
                        )
                    }
                    log("ranges updated syncToken=${result.snapshot.syncToken}")
                }
                is RangesRepository.UpdateResult.NotModified -> {
                    _state.update {
                        it.copy(updatingRanges = false, rangesMessage = "not-modified")
                    }
                    if (!silent) log("ranges not modified (ETag)")
                }
                is RangesRepository.UpdateResult.Failed -> {
                    _state.update {
                        it.copy(
                            updatingRanges = false,
                            rangesMessage = "failed:${result.message}",
                        )
                    }
                    log("ranges update failed, kept current: ${result.message}")
                }
            }
        }
    }

    // --- network ----------------------------------------------------------
    fun refreshNetworkInfo() {
        val caps = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
        val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val type = when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Other"
        }
        _state.update { it.copy(networkInfo = type, vpnActive = vpn) }
    }

    // --- stage 1 ----------------------------------------------------------
    fun startScan() {
        val state = _state.value
        if (state.scanning) return
        val snapshot = state.snapshot ?: run {
            _state.update { it.copy(error = "ranges not loaded") }; return
        }
        val targets: List<SampleTarget> = if (state.useManual) {
            try {
                val parsed = Sampler.parseManual(
                    state.manualText,
                    maxTargets = state.mode.totalBudget,
                    perRangeCap = state.mode.perRangeCap * 4,
                    seed = state.settings.seed,
                )
                if (parsed.errors.isNotEmpty()) {
                    log("manual input errors: ${parsed.errors.take(5)}")
                }
                parsed.targets
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }; return
            }
        } else {
            val chosen = snapshot.ranges.filter { it.cidr in state.selectedRanges }
            if (chosen.isEmpty()) {
                _state.update { it.copy(error = "no ranges selected") }; return
            }
            Sampler.sample(
                chosen, state.mode.totalBudget, state.mode.perRangeCap,
                state.settings.seed,
            )
        }
        if (targets.isEmpty()) {
            _state.update { it.copy(error = "no targets") }; return
        }
        if (!ProxyConfig.isValidHostname(state.settings.probeDomain)) {
            _state.update { it.copy(error = "invalid probe domain") }; return
        }
        _state.update { it.copy(scanning = true, error = null) }
        viewModelScope.launch {
            if (state.settings.witnessEnabled) {
                val (ok, detail) = Stage1Probe.witness(
                    state.settings.probeDomain, state.settings.probePath
                )
                _state.update { it.copy(witness = "${if (ok) "ok" else "fail"}:$detail") }
                log("witness ${if (ok) "ok" else "FAILED"} $detail")
            }
            val sessionId = dao.insertSession(
                SessionEntity(
                    startedAt = System.currentTimeMillis(),
                    mode = state.mode.name,
                    domain = state.settings.probeDomain,
                    total = targets.size,
                )
            )
            runScan(targets, sessionId, fresh = true)
        }
    }

    fun resumeCheckpoint() {
        viewModelScope.launch {
            val raw = settingsStore.checkpoint() ?: return@launch
            val lines = raw.lineSequence().toList()
            if (lines.isEmpty()) return@launch
            val header = lines.first().split('|')
            val sessionId = header.getOrNull(0)?.toLongOrNull() ?: 0L
            val modeName = header.getOrNull(1) ?: ScanMode.MEDIUM.name
            _state.update {
                it.copy(mode = runCatching { ScanMode.valueOf(modeName) }
                    .getOrDefault(ScanMode.MEDIUM))
            }
            val targets = lines.drop(1).mapNotNull { line ->
                val parts = line.split('|')
                if (parts.size < 4) null else SampleTarget(
                    parts[0], parts[1], parts[2], parts[3] == "1"
                )
            }
            if (targets.isEmpty()) {
                settingsStore.saveCheckpoint(null)
                _state.update { it.copy(hasCheckpoint = false) }
                return@launch
            }
            val existing = if (sessionId > 0) dao.results(sessionId).map { it.toProbe() }
            else emptyList()
            _state.update { it.copy(results = existing, done = existing.size) }
            runScan(targets, sessionId, fresh = false)
        }
    }

    private fun runScan(targets: List<SampleTarget>, sessionId: Long, fresh: Boolean) {
        val state = _state.value
        currentSessionId = sessionId
        pauseRequested = false
        remainingTargets = targets
        _state.update {
            it.copy(
                scanning = true, paused = false, error = null,
                total = it.done + targets.size,
                results = if (fresh) emptyList() else it.results,
                done = if (fresh) 0 else it.done,
                concurrencyNow = state.mode.concurrency,
            )
        }
        ScanService.start(appContext, "0 / ${targets.size}")
        log("scan started targets=${targets.size} mode=${state.mode.name}")
        scanJob = viewModelScope.launch(Dispatchers.Default) {
            val mode = _state.value.mode
            val adaptive = AdaptiveConcurrency(mode.concurrency, 4, mode.maxConcurrency)
            val index = AtomicInteger(0)
            val batch = mutableListOf<ResultEntity>()
            val pendingUi = mutableListOf<ProbeResult>()
            try {
                coroutineScope {
                    val workers = (0 until mode.maxConcurrency).map { workerId ->
                        async {
                            while (true) {
                                while (pauseRequested) delay(250)
                                if (workerId >= adaptive.current) {
                                    if (index.get() >= targets.size) break
                                    delay(150)
                                    continue
                                }
                                val i = index.getAndIncrement()
                                if (i >= targets.size) break
                                val target = targets[i]
                                var result = Stage1Probe.probe(
                                    target,
                                    _state.value.settings.probeDomain,
                                    _state.value.settings.probePath,
                                    mode,
                                )
                                var attempts = 1
                                while (attempts <= mode.retries &&
                                    result.grade == Grade.REJECTED &&
                                    result.reason in RETRYABLE
                                ) {
                                    attempts++
                                    result = Stage1Probe.probe(
                                        target,
                                        _state.value.settings.probeDomain,
                                        _state.value.settings.probePath,
                                        mode,
                                    ).copy(attempts = attempts)
                                }
                                val timeout = result.reason in TIMEOUT_REASONS
                                val newConcurrency =
                                    adaptive.record(result.isCandidate, timeout)
                                synchronized(batch) { batch.add(ResultEntity.from(sessionId, result)) }
                                val flushUi = synchronized(pendingUi) {
                                    pendingUi.add(result)
                                    if (pendingUi.size >= 10) {
                                        val items = pendingUi.toList()
                                        pendingUi.clear()
                                        items
                                    } else emptyList()
                                }
                                if (flushUi.isNotEmpty()) {
                                    _state.update { current ->
                                        current.copy(
                                            done = current.done + flushUi.size,
                                            results = current.results + flushUi,
                                            concurrencyNow = newConcurrency,
                                        )
                                    }
                                    val doneNow = _state.value.done
                                    ScanService.update(
                                        appContext,
                                        "$doneNow / ${_state.value.total} · " +
                                            "${_state.value.candidates.size} candidates"
                                    )
                                    if (doneNow % 200 < 10) {
                                        flushBatch(batch)
                                        saveCheckpoint(targets, index.get(), sessionId)
                                    }
                                }
                            }
                        }
                    }
                    workers.awaitAll()
                }
                synchronized(pendingUi) {
                    if (pendingUi.isNotEmpty()) {
                        val items = pendingUi.toList(); pendingUi.clear()
                        _state.update { current ->
                            current.copy(
                                done = current.done + items.size,
                                results = current.results + items,
                            )
                        }
                    }
                }
                flushBatch(batch)
                settingsStore.saveCheckpoint(null)
                val finalState = _state.value
                dao.updateSession(
                    sessionId, finalState.done, finalState.candidates.size,
                    "done", System.currentTimeMillis()
                )
                _state.update { it.copy(scanning = false, paused = false, hasCheckpoint = false) }
                log("scan done done=${finalState.done} candidates=${finalState.candidates.size}")
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    synchronized(pendingUi) {
                        if (pendingUi.isNotEmpty()) {
                            val items = pendingUi.toList(); pendingUi.clear()
                            _state.update { current ->
                                current.copy(
                                    done = current.done + items.size,
                                    results = current.results + items,
                                )
                            }
                        }
                    }
                    flushBatch(batch)
                    saveCheckpoint(targets, index.get(), sessionId)
                    val current = _state.value
                    dao.updateSession(
                        sessionId, current.done, current.candidates.size,
                        "stopped", System.currentTimeMillis()
                    )
                    _state.update {
                        it.copy(scanning = false, paused = false, hasCheckpoint = true)
                    }
                    log("scan stopped at ${current.done}/${current.total}, checkpoint saved")
                }
            } catch (e: Exception) {
                _state.update { it.copy(scanning = false, error = e.message) }
                log("scan error: ${e.message}")
            } finally {
                ScanService.stop(appContext)
            }
        }
    }

    private suspend fun flushBatch(batch: MutableList<ResultEntity>) {
        val copy = synchronized(batch) {
            val items = batch.toList(); batch.clear(); items
        }
        if (copy.isNotEmpty()) dao.insertResults(copy)
    }

    private suspend fun saveCheckpoint(
        targets: List<SampleTarget>, nextIndex: Int, sessionId: Long,
    ) {
        val remaining = targets.drop(nextIndex.coerceIn(0, targets.size))
        if (remaining.isEmpty()) {
            settingsStore.saveCheckpoint(null)
            return
        }
        val text = buildString {
            append(sessionId).append('|').append(_state.value.mode.name).append('\n')
            remaining.forEach { t ->
                append(t.ip).append('|').append(t.cidr).append('|')
                    .append(t.region).append('|').append(if (t.ipv6) "1" else "0")
                    .append('\n')
            }
        }
        // DataStore values must stay bounded; deep scans checkpoint the
        // first slice and say so in the log instead of truncating silently.
        if (text.length > 400_000) {
            log("checkpoint too large (${remaining.size} left); saving first part only")
            settingsStore.saveCheckpoint(text.take(400_000).substringBeforeLast('\n'))
        } else {
            settingsStore.saveCheckpoint(text)
        }
        _state.update { it.copy(hasCheckpoint = true) }
    }

    fun pauseScan(auto: Boolean = false) {
        if (!_state.value.scanning) return
        pauseRequested = true
        _state.update { it.copy(paused = true) }
        log(if (auto) "scan auto-paused (network)" else "scan paused")
    }

    fun resumeScan() {
        pauseRequested = false
        _state.update { it.copy(paused = false) }
        log("scan resumed")
    }

    fun stopScan() {
        scanJob?.cancel()
    }

    override fun onPause() = pauseScan()
    override fun onResume() = resumeScan()
    override fun onStop() = stopScan()

    // --- stage 2 ----------------------------------------------------------
    fun setConfigText(text: String) {
        _state.update { it.copy(configText = text) }
        if (text.isBlank()) {
            _state.update { it.copy(parsedConfig = null, configError = null) }
            return
        }
        when (val result = ProxyConfig.parse(text)) {
            is ProxyConfig.Result.Ok ->
                _state.update { it.copy(parsedConfig = result.config, configError = null) }
            is ProxyConfig.Result.Invalid ->
                _state.update { it.copy(parsedConfig = null, configError = result.message) }
        }
    }

    fun startStage2() {
        val state = _state.value
        val config = state.parsedConfig ?: return
        if (state.stage2Running) return
        val candidates = state.candidates.sortedByDescending { it.score }
        if (candidates.isEmpty()) {
            _state.update { it.copy(error = "no candidates") }; return
        }
        _state.update { it.copy(stage2Running = true, stage2Results = emptyMap()) }
        log("stage2 started candidates=${candidates.size} config=${config.redacted()}")
        stage2Job = viewModelScope.launch(Dispatchers.Default) {
            try {
                val semaphore = Semaphore(4)
                coroutineScope {
                    candidates.map { candidate ->
                        async {
                            semaphore.withPermit {
                                val result = Stage2Probe.probe(
                                    config, candidate.ip, state.settings.stage2Repeats
                                )
                                _state.update {
                                    it.copy(stage2Results = it.stage2Results + (candidate.ip to result))
                                }
                                log(
                                    "stage2 ${candidate.ip} ws=${result.wsUpgradeOk} " +
                                        "tunnel=${result.tunnelOk} " +
                                        "ok=${result.stats.successes}/${result.stats.attempts}"
                                )
                            }
                        }
                    }.awaitAll()
                }
            } catch (e: CancellationException) {
                log("stage2 stopped")
            } finally {
                _state.update { it.copy(stage2Running = false) }
            }
        }
    }

    fun stopStage2() {
        stage2Job?.cancel()
        _state.update { it.copy(stage2Running = false) }
    }

    // --- history ----------------------------------------------------------
    fun loadSession(sessionId: Long) {
        viewModelScope.launch {
            val results = dao.results(sessionId).map { it.toProbe() }
            _state.update {
                it.copy(
                    results = results, done = results.size, total = results.size,
                    stage2Results = emptyMap(),
                )
            }
            log("loaded session $sessionId results=${results.size}")
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            dao.deleteResults(sessionId)
            dao.deleteSession(sessionId)
        }
    }

    fun clearResults() {
        _state.update {
            it.copy(results = emptyList(), done = 0, total = 0, stage2Results = emptyMap())
        }
    }

    private fun log(message: String) {
        val line = "${System.currentTimeMillis()} $message"
        _state.update { it.copy(logs = (it.logs + line).takeLast(300)) }
    }

    companion object {
        private val RETRYABLE = setOf(
            RejectReason.TCP_TIMEOUT, RejectReason.HTTP_TIMEOUT, RejectReason.UNKNOWN
        )
        private val TIMEOUT_REASONS = setOf(
            RejectReason.TCP_TIMEOUT, RejectReason.HTTP_TIMEOUT
        )
    }
}
