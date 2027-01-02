package io.github.abolfazlmsr.cloudfrontscanner.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.abolfazlmsr.cloudfrontscanner.core.Grade
import io.github.abolfazlmsr.cloudfrontscanner.core.IpRange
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
import io.github.abolfazlmsr.cloudfrontscanner.core.Scoring
import io.github.abolfazlmsr.cloudfrontscanner.net.PingProbe
import io.github.abolfazlmsr.cloudfrontscanner.net.Stage1Probe
import io.github.abolfazlmsr.cloudfrontscanner.net.Stage2Probe
import io.github.abolfazlmsr.cloudfrontscanner.net.TcpSweep
import io.github.abolfazlmsr.cloudfrontscanner.service.ScanControl
import io.github.abolfazlmsr.cloudfrontscanner.service.ScanService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

enum class ScanPhase { IDLE, SWEEP, VERIFY, NEIGHBOR, DONE }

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
    val phase: ScanPhase = ScanPhase.IDLE,
    /** Targets in the current scan. */
    val total: Int = 0,
    /** Sweep progress (TCP phase). */
    val sweepDone: Int = 0,
    val sweepOpen: Int = 0,
    /** Verification progress (TLS+HTTP phase). */
    val verifyDone: Int = 0,
    val verifyTotal: Int = 0,
    /** Targets fully resolved (rejected or verified). This is the one
     *  headline counter: it only ever moves forward, at the speed work
     *  actually completes — unlike the sweep counter, which raced ahead
     *  and then stalled during TLS verification in v1.x. */
    val resolvedDone: Int = 0,
    /** Neighbour-expansion phase counters (separate bar, own total). */
    val neighborDone: Int = 0,
    val neighborTotal: Int = 0,
    val elapsedSeconds: Int = 0,
    /** Candidates only — rejected IPs are counted, not listed. */
    val results: List<ProbeResult> = emptyList(),
    val rejectedCounts: Map<RejectReason, Int> = emptyMap(),
    val scanRatePerSec: Int = 0,
    /** Timeouts being retried inside the current chunk (informational;
     *  the checked counter never moves backward for retries). */
    val retrying: Int = 0,
    /** How many top candidates the real config test covers. */
    val stage2Limit: Int = 20,
    val etaSeconds: Int? = null,
    val witness: String? = null,
    val networkInfo: String = "",
    val vpnActive: Boolean = false,
    val configText: String = "",
    val configError: String? = null,
    val parsedConfig: ProxyConfig? = null,
    val stage2Running: Boolean = false,
    val stage2Done: Int = 0,
    val stage2Total: Int = 0,
    val stage2Results: Map<String, Stage2Result> = emptyMap(),
    val speedRunningIp: String? = null,
    val sessions: List<SessionEntity> = emptyList(),
    val hasCheckpoint: Boolean = false,
    val logs: List<String> = emptyList(),
    val error: String? = null,
) {
    val candidates: List<ProbeResult> get() = results
    val done: Int get() = resolvedDone
    val gradeA: Int get() = results.count { it.grade == Grade.A }
    val gradeB: Int get() = results.count { it.grade == Grade.B }
    val gradeC: Int get() = results.count { it.grade == Grade.C }
    val rejectedTotal: Int get() = rejectedCounts.values.sum()
    /** One monotonic bar over the fixed total: checked only grows. */
    val progress: Float
        get() = when {
            total == 0 -> 0f
            phase == ScanPhase.DONE -> 1f
            else -> (resolvedDone.toFloat() / total).coerceIn(0f, 1f)
        }
}


/** Actions the UI can trigger; lets screenshot tests render every screen
 *  with a fake state and no Android services. */
interface ScannerActions {
    fun updateSettings(transform: (AppSettings) -> AppSettings)
    fun setMode(mode: ScanMode)
    fun setManualText(text: String)
    fun setUseManual(value: Boolean)
    fun setIpFamily(family: String)
    fun toggleRange(cidr: String)
    fun setRangeGroup(filter: (IpRange) -> Boolean, selected: Boolean)
    fun clearRangeSelection()
    fun updateRanges(silent: Boolean = false)
    fun startScan()
    fun pauseScan(auto: Boolean = false)
    fun resumeScan()
    fun stopScan()
    fun setConfigText(text: String)
    fun setStage2Limit(limit: Int)
    fun startStage2()
    fun stopStage2()
    fun speedTest(ip: String)
    fun scanNeighbors()
    fun loadSession(sessionId: Long)
    fun deleteSession(sessionId: Long)
    fun clearResults()
}

class ScannerViewModel(application: Application) : AndroidViewModel(application),
    ScanControl.Listener, ScannerActions {

    private val appContext: Context = application.applicationContext
    private val settingsStore = SettingsStore(appContext)
    private val rangesRepository = RangesRepository(appContext, settingsStore)
    private val dao = ScanDatabase.get(appContext).dao()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var stage2Job: Job? = null
    private var speedJob: Job? = null
    @Volatile private var pauseRequested = false
    private var currentSessionId: Long = 0
    private val connectivity =
        appContext.getSystemService(ConnectivityManager::class.java)

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            log("network lost")
            if (_state.value.scanning && !_state.value.paused) pauseScan(auto = true)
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
                        selectedRanges = defaultSelection(snapshot, it.settings.ipFamily),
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

    private fun defaultSelection(snapshot: RangesSnapshot, family: String): Set<String> =
        snapshot.ranges.filter { range ->
            range.isGlobal && when (family) {
                "v6" -> range.ipv6
                "both" -> true
                else -> !range.ipv6
            }
        }.map { it.cidr }.toSet()

    // --- settings ---------------------------------------------------------
    override fun updateSettings(transform: (AppSettings) -> AppSettings) {
        // Optimistic local update so controls respond instantly; the
        // DataStore flow then confirms the same value.
        _state.update { it.copy(settings = transform(it.settings)) }
        viewModelScope.launch { settingsStore.update(transform) }
    }

    override fun setMode(mode: ScanMode) = _state.update { it.copy(mode = mode) }
    override fun setManualText(text: String) = _state.update { it.copy(manualText = text) }
    override fun setUseManual(value: Boolean) = _state.update { it.copy(useManual = value) }

    override fun setIpFamily(family: String) {
        updateSettings { it.copy(ipFamily = family) }
        val snapshot = _state.value.snapshot ?: return
        _state.update { it.copy(selectedRanges = defaultSelection(snapshot, family)) }
    }

    override fun toggleRange(cidr: String) = _state.update {
        val selected = it.selectedRanges.toMutableSet()
        if (!selected.add(cidr)) selected.remove(cidr)
        it.copy(selectedRanges = selected)
    }

    /** Adds/removes a whole group without wiping the rest of the selection. */
    override fun setRangeGroup(filter: (IpRange) -> Boolean, selected: Boolean) {
        val snapshot = _state.value.snapshot ?: return
        val group = snapshot.ranges.filter(filter).map { it.cidr }.toSet()
        _state.update {
            it.copy(
                selectedRanges = if (selected) it.selectedRanges + group
                else it.selectedRanges - group
            )
        }
    }

    override fun clearRangeSelection() = _state.update { it.copy(selectedRanges = emptySet()) }

    override fun updateRanges(silent: Boolean) {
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
                            ).ifEmpty { defaultSelection(result.snapshot, it.settings.ipFamily) },
                        )
                    }
                    log("ranges updated syncToken=${result.snapshot.syncToken}")
                }
                is RangesRepository.UpdateResult.NotModified -> {
                    _state.update { it.copy(updatingRanges = false, rangesMessage = "not-modified") }
                    if (!silent) log("ranges not modified (ETag)")
                }
                is RangesRepository.UpdateResult.Failed -> {
                    _state.update {
                        it.copy(updatingRanges = false, rangesMessage = "failed:${result.message}")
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
    override fun startScan() {
        val state = _state.value
        if (state.scanning) return
        val snapshot = state.snapshot ?: run {
            _state.update { it.copy(error = "ranges not loaded") }; return
        }
        val budget = if (state.settings.scanCount > 0) state.settings.scanCount
        else state.mode.totalBudget
        // Fresh sample every scan (the fixed seed used to re-probe the
        // exact same IPs forever); the seed is logged for reproducibility.
        val effectiveSeed = state.settings.seed xor System.currentTimeMillis()
        log("scan seed=$effectiveSeed")
        val perRangeCap = maxOf(state.mode.perRangeCap, budget / 50)
        val targets: List<SampleTarget> = if (state.useManual) {
            try {
                val parsed = Sampler.parseManual(
                    state.manualText,
                    maxTargets = budget,
                    perRangeCap = perRangeCap * 4,
                    seed = effectiveSeed,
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
            Sampler.sample(chosen, budget, perRangeCap, effectiveSeed)
        }
        if (targets.isEmpty()) {
            _state.update { it.copy(error = "no targets") }; return
        }
        // When the user pasted a config, its SNI is the most truthful
        // stage-1 target; otherwise the chosen/default domain is used.
        val config = state.parsedConfig
        val domain = config?.effectiveSni?.takeIf { ProxyConfig.isValidHostname(it) }
            ?: state.settings.probeDomain
        if (!ProxyConfig.isValidHostname(domain)) {
            _state.update { it.copy(error = "invalid probe domain") }; return
        }
        beginScan(targets, domain, autoNeighbor = state.settings.neighborAuto && !state.useManual)
    }

    private fun beginScan(
        targets: List<SampleTarget>,
        domain: String,
        autoNeighbor: Boolean,
        neighborOnly: Boolean = false,
    ) {
        val state = _state.value
        stage2Job?.cancel()
        speedJob?.cancel()
        _state.update { it.copy(scanning = true, error = null, speedRunningIp = null) }
        viewModelScope.launch {
            if (state.settings.witnessEnabled) {
                val config = state.parsedConfig
                val (ok, detail) = Stage1Probe.witness(
                    domain, if (config != null) "/" else state.settings.probePath
                )
                _state.update { it.copy(witness = "${if (ok) "ok" else "fail"}:$detail") }
                log("witness ${if (ok) "ok" else "FAILED"} $detail domain=$domain")
            }
            val sessionId = dao.insertSession(
                SessionEntity(
                    startedAt = System.currentTimeMillis(),
                    mode = state.mode.name,
                    domain = domain,
                    total = targets.size,
                )
            )
            runScan(targets, sessionId, domain, autoNeighbor, neighborOnly)
        }
    }

    /** Manual neighbour discovery around the best current finds. */
    override fun scanNeighbors() {
        val state = _state.value
        if (state.scanning || state.results.isEmpty()) return
        val targets = Sampler.neighbors(
            hits = state.results,
            alreadyScanned = state.results.map { it.ip }.toSet(),
            cap = 400,
        )
        if (targets.isEmpty()) return
        val config = state.parsedConfig
        val domain = config?.effectiveSni?.takeIf { ProxyConfig.isValidHostname(it) }
            ?: state.settings.probeDomain
        log("neighbor scan targets=${targets.size}")
        beginScan(targets, domain, autoNeighbor = false, neighborOnly = true)
    }

    /**
     * Single-pass chunked pipeline: the total is fixed up front, each
     * chunk goes sweep -> verify -> ping, results stream in from the
     * first chunk. The headline counter is *resolved* targets (finally
     * rejected or verified), so it moves at the speed work completes and
     * never jumps or stalls the way the v1.x sweep counter did.
     * After the main pass, neighbour expansion probes addresses around
     * verified hits as its own labelled phase with its own counter.
     */
    private fun runScan(
        targets: List<SampleTarget>,
        sessionId: Long,
        domain: String,
        autoNeighbor: Boolean,
        neighborOnly: Boolean,
    ) {
        val state = _state.value
        val mode = state.mode
        val path = if (state.parsedConfig != null &&
            domain == state.parsedConfig.effectiveSni
        ) "/" else state.settings.probePath
        currentSessionId = sessionId
        pauseRequested = false
        _state.update {
            it.copy(
                scanning = true, paused = false, error = null,
                phase = if (neighborOnly) ScanPhase.NEIGHBOR else ScanPhase.SWEEP,
                total = targets.size, sweepDone = 0, sweepOpen = 0,
                verifyDone = 0, verifyTotal = 0, retrying = 0,
                resolvedDone = 0, neighborDone = 0,
                neighborTotal = if (neighborOnly) targets.size else 0,
                elapsedSeconds = 0,
                results = emptyList(), rejectedCounts = emptyMap(),
                scanRatePerSec = 0, etaSeconds = null,
                stage2Results = emptyMap(), stage2Done = 0, stage2Total = 0,
            )
        }
        ScanService.start(appContext, "0 / ${targets.size}")
        log("scan started targets=${targets.size} mode=${mode.name} domain=$domain")
        scanJob = viewModelScope.launch(Dispatchers.Default) {
            val startedAt = System.nanoTime() / 1_000_000
            val found = mutableListOf<ProbeResult>()
            val rejected = HashMap<RejectReason, Int>()
            val scannedIps = HashSet<String>()
            var openTotal = 0
            var resolvedTotal = 0
            var neighborResolved = 0

            fun publishProgress() {
                val now = System.nanoTime() / 1_000_000
                val elapsed = ((now - startedAt) / 1000).toInt()
                val resolvedAll = resolvedTotal + neighborResolved
                val rate = if (elapsed >= 2 && resolvedAll > 0)
                    resolvedAll / elapsed else 0
                val remaining = (targets.size - resolvedTotal).coerceAtLeast(0)
                _state.update {
                    it.copy(
                        resolvedDone = maxOf(it.resolvedDone, resolvedTotal),
                        neighborDone = maxOf(it.neighborDone, neighborResolved),
                        sweepOpen = openTotal,
                        elapsedSeconds = elapsed,
                        scanRatePerSec = rate,
                        etaSeconds = if (rate > 0 && remaining > 0)
                            remaining / rate else null,
                        rejectedCounts = synchronized(rejected) { rejected.toMap() },
                    )
                }
            }

            suspend fun pass(passTargets: List<SampleTarget>, isNeighbor: Boolean) {
                var checkedBase = 0
                for (chunk in passTargets.chunked(mode.chunkSize)) {
                    _state.update {
                        it.copy(
                            phase = if (isNeighbor) ScanPhase.NEIGHBOR
                            else ScanPhase.SWEEP,
                            retrying = 0,
                        )
                    }
                    chunk.forEach { scannedIps.add(it.ip) }
                    var pending = chunk
                    val openTargets = LinkedHashMap<String, Pair<SampleTarget, Long?>>()
                    val chunkResolvedBase =
                        if (isNeighbor) neighborResolved else resolvedTotal
                    for (attempt in 0..mode.tcpRetries) {
                        if (pending.isEmpty()) break
                        if (attempt > 0) {
                            _state.update { it.copy(retrying = pending.size) }
                            log("retrying ${pending.size} timeouts (chunk at $checkedBase)")
                        }
                        val timeout = mode.tcpTimeoutMs + attempt * 700L
                        val outcomes = TcpSweep.sweep(
                            pending, 443, timeout, mode.tcpConcurrency,
                            mode.launchesPerSecond,
                            isPaused = { pauseRequested },
                        ) { doneInPass, openInPass ->
                            // Resolved during sweep = finished minus the
                            // opens still awaiting verification.
                            val sweptResolved = if (attempt == 0)
                                (doneInPass - openInPass).coerceAtLeast(0)
                            else (chunk.size - openTargets.size).coerceAtLeast(0)
                            val value = chunkResolvedBase + sweptResolved
                            if (isNeighbor) {
                                if (value > neighborResolved) neighborResolved = value
                            } else if (value > resolvedTotal) {
                                resolvedTotal = value
                            }
                            _state.update {
                                it.copy(
                                    sweepDone = maxOf(
                                        it.sweepDone,
                                        if (isNeighbor) it.sweepDone
                                        else checkedBase +
                                            if (attempt == 0) doneInPass else chunk.size
                                    ),
                                )
                            }
                            publishProgress()
                        }
                        val retry = mutableListOf<SampleTarget>()
                        for (outcome in outcomes) {
                            when {
                                outcome.open ->
                                    openTargets[outcome.target.ip] =
                                        outcome.target to outcome.tcpMs
                                outcome.reason == RejectReason.TCP_TIMEOUT &&
                                    attempt < mode.tcpRetries -> retry.add(outcome.target)
                                else -> synchronized(rejected) {
                                    rejected.merge(outcome.reason, 1, Int::plus)
                                }
                            }
                        }
                        pending = retry
                    }
                    openTotal += openTargets.size
                    _state.update { it.copy(retrying = 0) }
                    publishProgress()

                    if (openTargets.isNotEmpty()) {
                        _state.update {
                            it.copy(
                                phase = if (isNeighbor) ScanPhase.NEIGHBOR
                                else ScanPhase.VERIFY,
                                verifyTotal = it.verifyTotal + openTargets.size,
                            )
                        }
                        val batch = mutableListOf<ResultEntity>()
                        val retryVerify =
                            mutableListOf<Pair<SampleTarget, Long?>>()

                        suspend fun verifyOne(
                            target: SampleTarget,
                            tcpMs: Long?,
                            attempts: Int,
                            allowRetry: Boolean,
                        ) {
                            var result = Stage1Probe.probe(
                                target, domain, path, mode, tcpMs, attempts
                            )
                            if (isNeighbor) result = result.copy(neighbor = true)
                            val retryable = result.reason in setOf(
                                RejectReason.TLS_HANDSHAKE,
                                RejectReason.HTTP_TIMEOUT,
                                RejectReason.UNKNOWN,
                            )
                            if (!result.isCandidate && allowRetry && retryable &&
                                mode.verifyRetries > 0
                            ) {
                                // One quiet retry before rejecting an IP
                                // whose port answered: DPI resets are not
                                // proof of death.
                                synchronized(retryVerify) {
                                    retryVerify.add(target to tcpMs)
                                }
                                return
                            }
                            if (result.isCandidate) {
                                val ping = PingProbe.measure(target.ip)
                                if (ping != null) {
                                    result = Scoring.rescore(
                                        result.copy(
                                            pingMs = ping.medianMs,
                                            pingJitterMs = ping.jitterMs,
                                            pingLossPercent = ping.lossPercent,
                                        )
                                    )
                                }
                                val snapshot = synchronized(found) {
                                    found.removeAll { it.ip == result.ip }
                                    found.add(result)
                                    found.sortedWith(
                                        compareByDescending<ProbeResult> { it.score }
                                            .thenBy { it.pingMs ?: Long.MAX_VALUE }
                                    )
                                }
                                _state.update { it.copy(results = snapshot) }
                            } else {
                                synchronized(rejected) {
                                    rejected.merge(result.reason, 1, Int::plus)
                                }
                            }
                            synchronized(batch) {
                                batch.add(ResultEntity.from(sessionId, result))
                            }
                            if (isNeighbor) neighborResolved++ else resolvedTotal++
                            _state.update {
                                it.copy(verifyDone = it.verifyDone + 1)
                            }
                            publishProgress()
                        }

                        val semaphore = Semaphore(mode.verifyConcurrency)
                        coroutineScope {
                            openTargets.values.map { (target, tcpMs) ->
                                async {
                                    while (pauseRequested) delay(200)
                                    semaphore.withPermit {
                                        verifyOne(target, tcpMs, 1, allowRetry = true)
                                    }
                                }
                            }.awaitAll()
                        }
                        if (retryVerify.isNotEmpty()) {
                            _state.update { it.copy(retrying = retryVerify.size) }
                            val retrySemaphore = Semaphore(2)
                            coroutineScope {
                                retryVerify.map { (target, tcpMs) ->
                                    async {
                                        while (pauseRequested) delay(200)
                                        retrySemaphore.withPermit {
                                            verifyOne(target, tcpMs, 2, allowRetry = false)
                                        }
                                    }
                                }.awaitAll()
                            }
                            _state.update { it.copy(retrying = 0) }
                        }
                        flushBatch(batch)
                    }
                    // Chunk fully resolved, whatever path each target took.
                    val chunkEnd = chunkResolvedBase + chunk.size
                    if (isNeighbor) {
                        if (chunkEnd > neighborResolved) neighborResolved = chunkEnd
                    } else if (chunkEnd > resolvedTotal) {
                        resolvedTotal = chunkEnd
                    }
                    checkedBase += chunk.size
                    publishProgress()
                    ScanService.update(
                        appContext,
                        "${_state.value.resolvedDone} / ${targets.size} · " +
                            "${_state.value.results.size} candidates"
                    )
                }
            }

            try {
                pass(targets, isNeighbor = neighborOnly)
                if (neighborOnly) {
                    // Manual neighbour scan: its own total is the headline.
                    resolvedTotal = neighborResolved
                    neighborResolved = 0
                } else if (autoNeighbor && found.isNotEmpty()) {
                    val cap = minOf(400, maxOf(120, targets.size / 5))
                    val neighbors = Sampler.neighbors(
                        hits = synchronized(found) { found.toList() },
                        alreadyScanned = scannedIps,
                        cap = cap,
                    )
                    if (neighbors.isNotEmpty()) {
                        _state.update {
                            it.copy(
                                phase = ScanPhase.NEIGHBOR,
                                neighborTotal = neighbors.size,
                                neighborDone = 0,
                            )
                        }
                        log("neighbor expansion targets=${neighbors.size}")
                        pass(neighbors, isNeighbor = true)
                    }
                }
                settingsStore.saveCheckpoint(null)
                val finalState = _state.value
                dao.updateSession(
                    sessionId,
                    finalState.total + finalState.neighborTotal,
                    finalState.results.size,
                    "done", System.currentTimeMillis()
                )
                _state.update {
                    it.copy(
                        scanning = false, paused = false, hasCheckpoint = false,
                        phase = ScanPhase.DONE,
                        resolvedDone = targets.size,
                        sweepDone = targets.size,
                        neighborDone = it.neighborTotal,
                        etaSeconds = null, retrying = 0,
                        rejectedCounts = synchronized(rejected) { rejected.toMap() },
                    )
                }
                val seconds = (System.nanoTime() / 1_000_000 - startedAt) / 1000
                log("scan done candidates=${finalState.results.size} " +
                    "rejected=${rejected.values.sum()} in ${seconds}s")
                if (finalState.results.isEmpty()) {
                    log("no candidates: try another mode, more ranges, or check VPN off")
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    val current = _state.value
                    dao.updateSession(
                        sessionId, current.resolvedDone, current.results.size,
                        "stopped", System.currentTimeMillis()
                    )
                    _state.update {
                        it.copy(scanning = false, paused = false, phase = ScanPhase.IDLE)
                    }
                    log("scan stopped checked=${current.resolvedDone}/${current.total} " +
                        "candidates=${current.results.size}")
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(scanning = false, phase = ScanPhase.IDLE, error = e.message)
                }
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

    override fun pauseScan(auto: Boolean) {
        if (!_state.value.scanning) return
        pauseRequested = true
        _state.update { it.copy(paused = true) }
        log(if (auto) "scan auto-paused (network)" else "scan paused")
    }

    override fun resumeScan() {
        pauseRequested = false
        _state.update { it.copy(paused = false) }
        log("scan resumed")
    }

    override fun stopScan() {
        scanJob?.cancel()
    }

    override fun onPause() = pauseScan()
    override fun onResume() = resumeScan()
    override fun onStop() = stopScan()

    // --- stage 2 ----------------------------------------------------------
    override fun setConfigText(text: String) {
        _state.update { it.copy(configText = text) }
        if (text.isBlank()) {
            _state.update { it.copy(parsedConfig = null, configError = null) }
            return
        }
        when (val result = ProxyConfig.parse(text)) {
            is ProxyConfig.Result.Ok -> {
                val config = result.config
                val unsupported = when {
                    config.security == "reality" -> "reality is not supported for CloudFront WS test"
                    !config.isWebSocket -> "only WebSocket transport works through CloudFront"
                    else -> null
                }
                _state.update {
                    it.copy(parsedConfig = config, configError = unsupported)
                }
            }
            is ProxyConfig.Result.Invalid ->
                _state.update { it.copy(parsedConfig = null, configError = result.message) }
        }
    }

    override fun setStage2Limit(limit: Int) =
        _state.update { it.copy(stage2Limit = limit) }

    override fun startStage2() {
        val state = _state.value
        val config = state.parsedConfig ?: return
        if (state.stage2Running) return
        val candidates = state.results.sortedByDescending { it.score }
            .take(state.stage2Limit)
        if (candidates.isEmpty()) {
            _state.update { it.copy(error = "no candidates") }; return
        }
        _state.update {
            it.copy(
                stage2Running = true, stage2Results = emptyMap(),
                stage2Done = 0, stage2Total = candidates.size,
            )
        }
        log("stage2 started candidates=${candidates.size} config=${config.redacted()}")
        stage2Job = viewModelScope.launch(Dispatchers.Default) {
            try {
                val semaphore = Semaphore(state.settings.stage2Concurrency)
                val done = AtomicInteger(0)
                coroutineScope {
                    candidates.map { candidate ->
                        async {
                            semaphore.withPermit {
                                val result = Stage2Probe.probe(
                                    config, candidate.ip, state.settings.stage2Repeats
                                )
                                val doneNow = done.incrementAndGet()
                                _state.update {
                                    it.copy(
                                        stage2Results = it.stage2Results + (candidate.ip to result),
                                        stage2Done = doneNow,
                                    )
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

    override fun stopStage2() {
        stage2Job?.cancel()
        _state.update { it.copy(stage2Running = false) }
    }

    /** Real download+upload transfer through the tunnel for one proven IP. */
    override fun speedTest(ip: String) {
        val state = _state.value
        val config = state.parsedConfig ?: return
        if (state.speedRunningIp != null) return
        _state.update { it.copy(speedRunningIp = ip) }
        log("speed test $ip size=${state.settings.speedSizeKb}KB/direction")
        speedJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val outcome = Stage2Probe.speedTest(config, ip, state.settings.speedSizeKb)
                _state.update { current ->
                    val existing = current.stage2Results[ip]
                    if (existing == null) current.copy(speedRunningIp = null)
                    else current.copy(
                        speedRunningIp = null,
                        stage2Results = current.stage2Results + (ip to existing.copy(
                            downloadMbps = outcome.downloadMbps,
                            uploadMbps = outcome.uploadMbps,
                            speedError = outcome.error,
                            bytesIn = existing.bytesIn + outcome.bytesIn,
                            bytesOut = existing.bytesOut + outcome.bytesOut,
                        )),
                    )
                }
                log("speed $ip down=${outcome.downloadMbps} up=${outcome.uploadMbps} " +
                    "err=${outcome.error}")
            } catch (e: CancellationException) {
                _state.update { it.copy(speedRunningIp = null) }
            }
        }
    }

    fun stopSpeedTest() {
        speedJob?.cancel()
        _state.update { it.copy(speedRunningIp = null) }
    }

    // --- history ----------------------------------------------------------
    override fun loadSession(sessionId: Long) {
        viewModelScope.launch {
            val results = dao.results(sessionId).map { it.toProbe() }
                .filter { it.isCandidate }
                .sortedByDescending { it.score }
            _state.update {
                it.copy(
                    results = results, total = results.size,
                    resolvedDone = results.size,
                    neighborDone = 0, neighborTotal = 0,
                    sweepDone = results.size, sweepOpen = results.size,
                    verifyDone = results.size, verifyTotal = results.size,
                    phase = ScanPhase.DONE, stage2Results = emptyMap(),
                    stage2Done = 0, stage2Total = 0,
                )
            }
            log("loaded session $sessionId candidates=${results.size}")
        }
    }

    override fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            dao.deleteResults(sessionId)
            dao.deleteSession(sessionId)
        }
    }

    override fun clearResults() {
        _state.update {
            it.copy(
                results = emptyList(), total = 0, sweepDone = 0, sweepOpen = 0,
                resolvedDone = 0, neighborDone = 0, neighborTotal = 0,
                verifyDone = 0, verifyTotal = 0, rejectedCounts = emptyMap(),
                stage2Results = emptyMap(), phase = ScanPhase.IDLE,
            )
        }
    }

    private fun log(message: String) {
        val line = "${System.currentTimeMillis()} $message"
        _state.update { it.copy(logs = (it.logs + line).takeLast(300)) }
    }
}
