package io.github.abolfazlmsr.cloudfrontscanner.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.abolfazlmsr.cloudfrontscanner.core.Grade
import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.RangesParser
import io.github.abolfazlmsr.cloudfrontscanner.core.RangesSnapshot
import io.github.abolfazlmsr.cloudfrontscanner.core.RejectReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

private val Context.dataStore by preferencesDataStore(name = "settings")

data class AppSettings(
    val language: String = "fa",
    val theme: String = "system", // system | dark | light
    val autoUpdateRanges: Boolean = true,
    val witnessEnabled: Boolean = true,
    val stage2Repeats: Int = 3,
    val probeDomain: String = DEFAULT_DOMAIN,
    val probePath: String = DEFAULT_PATH,
    val seed: Long = 42L,
    /** 0 = use the mode budget; otherwise the user's scan count. */
    val scanCount: Int = 0,
    /** v4 | v6 | both — which families the range selection feeds. */
    val ipFamily: String = "v4",
    val stage2Concurrency: Int = 4,
    /** Speed-test transfer size per direction, KB. */
    val speedSizeKb: Int = 1024,
    /** After the main pass, probe neighbours of verified hits. Edge IPs
     *  cluster, so this is where most extra finds come from. */
    val neighborAuto: Boolean = true,
) {
    companion object {
        const val DEFAULT_DOMAIN = "d7uri8nf7uskq.cloudfront.net"
        const val DEFAULT_PATH = "/tools/list-cloudfront-ips"
    }
}

class SettingsStore(private val context: Context) {
    private val updateMutex = kotlinx.coroutines.sync.Mutex()
    private object Keys {
        val language = stringPreferencesKey("language")
        val theme = stringPreferencesKey("theme")
        val autoUpdate = booleanPreferencesKey("auto_update_ranges")
        val witness = booleanPreferencesKey("witness")
        val repeats = longPreferencesKey("stage2_repeats")
        val domain = stringPreferencesKey("probe_domain")
        val path = stringPreferencesKey("probe_path")
        val seed = longPreferencesKey("seed")
        val rangesEtag = stringPreferencesKey("ranges_etag")
        val rangesFetchedAt = longPreferencesKey("ranges_fetched_at")
        val checkpoint = stringPreferencesKey("checkpoint")
        val scanCount = longPreferencesKey("scan_count")
        val ipFamily = stringPreferencesKey("ip_family")
        val stage2Concurrency = longPreferencesKey("stage2_concurrency")
        val speedSizeKb = longPreferencesKey("speed_size_kb")
        val neighborAuto = booleanPreferencesKey("neighbor_auto")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            language = prefs[Keys.language] ?: "fa",
            theme = prefs[Keys.theme] ?: "system",
            autoUpdateRanges = prefs[Keys.autoUpdate] ?: true,
            witnessEnabled = prefs[Keys.witness] ?: true,
            stage2Repeats = (prefs[Keys.repeats] ?: 3L).toInt().coerceIn(3, 10),
            probeDomain = prefs[Keys.domain] ?: AppSettings.DEFAULT_DOMAIN,
            probePath = prefs[Keys.path] ?: AppSettings.DEFAULT_PATH,
            seed = prefs[Keys.seed] ?: 42L,
            scanCount = (prefs[Keys.scanCount] ?: 0L).toInt().coerceIn(0, 50_000),
            ipFamily = prefs[Keys.ipFamily]?.takeIf { it in setOf("v4", "v6", "both") } ?: "v4",
            stage2Concurrency = (prefs[Keys.stage2Concurrency] ?: 4L).toInt().coerceIn(1, 16),
            speedSizeKb = (prefs[Keys.speedSizeKb] ?: 1024L).toInt().coerceIn(64, 10_240),
            neighborAuto = prefs[Keys.neighborAuto] ?: true,
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        updateMutex.lock()
        try {
        val current = settings.first()
        val next = transform(current)
        context.dataStore.edit { prefs ->
            prefs[Keys.language] = next.language
            prefs[Keys.theme] = next.theme
            prefs[Keys.autoUpdate] = next.autoUpdateRanges
            prefs[Keys.witness] = next.witnessEnabled
            prefs[Keys.repeats] = next.stage2Repeats.toLong()
            prefs[Keys.domain] = next.probeDomain
            prefs[Keys.path] = next.probePath
            prefs[Keys.seed] = next.seed
            prefs[Keys.scanCount] = next.scanCount.toLong()
            prefs[Keys.ipFamily] = next.ipFamily
            prefs[Keys.stage2Concurrency] = next.stage2Concurrency.toLong()
            prefs[Keys.speedSizeKb] = next.speedSizeKb.toLong()
            prefs[Keys.neighborAuto] = next.neighborAuto
        }
        } finally {
            updateMutex.unlock()
        }
    }

    suspend fun rangesMeta(): Pair<String?, Long> {
        val prefs = context.dataStore.data.first()
        return prefs[Keys.rangesEtag] to (prefs[Keys.rangesFetchedAt] ?: 0L)
    }

    suspend fun saveRangesMeta(etag: String?, fetchedAt: Long) {
        context.dataStore.edit { prefs ->
            if (etag == null) prefs.remove(Keys.rangesEtag) else prefs[Keys.rangesEtag] = etag
            prefs[Keys.rangesFetchedAt] = fetchedAt
        }
    }

    suspend fun saveCheckpoint(value: String?) {
        context.dataStore.edit { prefs ->
            if (value == null) prefs.remove(Keys.checkpoint) else prefs[Keys.checkpoint] = value
        }
    }

    suspend fun checkpoint(): String? = context.dataStore.data.first()[Keys.checkpoint]
}

/**
 * Bundled snapshot + validated updates. A failed or older update never
 * replaces the working copy; the previous file is kept for rollback.
 */
class RangesRepository(
    private val context: Context,
    private val settings: SettingsStore,
) {
    private val currentFile get() = File(context.filesDir, "cloudfront-ranges.json")
    private val backupFile get() = File(context.filesDir, "cloudfront-ranges.backup.json")

    suspend fun load(): RangesSnapshot = withContext(Dispatchers.IO) {
        val (etag, fetchedAt) = settings.rangesMeta()
        if (currentFile.exists()) {
            val parsed = RangesParser.parse(currentFile.readText(), etag, fetchedAt)
            if (parsed is RangesParser.Result.Ok) return@withContext parsed.snapshot
            // Corrupt download: roll back to the backup, else to the bundle.
            if (backupFile.exists()) {
                val backup = RangesParser.parse(backupFile.readText(), null, fetchedAt)
                if (backup is RangesParser.Result.Ok) {
                    backupFile.copyTo(currentFile, overwrite = true)
                    return@withContext backup.snapshot
                }
            }
        }
        val bundled = context.assets.open("cloudfront-ranges.json")
            .bufferedReader().use { it.readText() }
        when (val parsed = RangesParser.parse(bundled)) {
            is RangesParser.Result.Ok -> parsed.snapshot
            is RangesParser.Result.Invalid ->
                error("bundled snapshot invalid: ${parsed.message}")
        }
    }

    sealed interface UpdateResult {
        data class Updated(val snapshot: RangesSnapshot) : UpdateResult
        data class NotModified(val snapshot: RangesSnapshot) : UpdateResult
        data class Failed(val message: String, val snapshot: RangesSnapshot) : UpdateResult
    }

    suspend fun update(current: RangesSnapshot): UpdateResult = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(RangesParser.SOURCE_URL)
            .header("User-Agent", "CloudFrontScanner/2.0")
            .apply { current.etag?.let { header("If-None-Match", it) } }
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (response.code == 304) return@withContext UpdateResult.NotModified(current)
                if (!response.isSuccessful) {
                    return@withContext UpdateResult.Failed("HTTP ${response.code}", current)
                }
                val body = response.body?.string()
                    ?: return@withContext UpdateResult.Failed("empty body", current)
                if (body.length > 8_000_000) {
                    return@withContext UpdateResult.Failed("ranges file too large", current)
                }
                val now = System.currentTimeMillis()
                when (val parsed = RangesParser.parse(body, response.header("ETag"), now)) {
                    is RangesParser.Result.Invalid ->
                        UpdateResult.Failed(parsed.message, current)
                    is RangesParser.Result.Ok -> {
                        if (!RangesParser.shouldReplace(current, parsed.snapshot)) {
                            UpdateResult.Failed("older syncToken, kept current", current)
                        } else {
                            if (currentFile.exists()) {
                                currentFile.copyTo(backupFile, overwrite = true)
                            }
                            val tmp = File(context.filesDir, "cloudfront-ranges.tmp")
                            tmp.writeText(body)
                            if (!tmp.renameTo(currentFile)) {
                                tmp.copyTo(currentFile, overwrite = true)
                                tmp.delete()
                            }
                            settings.saveRangesMeta(parsed.snapshot.etag, now)
                            UpdateResult.Updated(parsed.snapshot)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            UpdateResult.Failed(e.message ?: e.javaClass.simpleName, current)
        }
    }
}

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val finishedAt: Long = 0,
    val mode: String,
    val domain: String,
    val total: Int,
    val done: Int = 0,
    val candidates: Int = 0,
    val status: String = "running", // running | paused | done | stopped
)

@Entity(tableName = "results", indices = [androidx.room.Index("sessionId")])
data class ResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val ip: String,
    val cidr: String,
    val region: String,
    val ipv6: Boolean,
    val tcpMs: Long?,
    val tlsMs: Long?,
    val ttfbMs: Long?,
    val totalMs: Long?,
    val httpStatus: Int?,
    val cfPop: String?,
    val cfId: String?,
    val via: String?,
    val server: String?,
    val xCache: String?,
    val alpn: String?,
    val tlsVersion: String?,
    val grade: String,
    val reason: String,
    val score: Int,
    val attempts: Int,
    val checkedAt: Long,
    val port: Int = 443,
    val pingMs: Long? = null,
    val pingJitterMs: Long? = null,
    val pingLossPercent: Int = 0,
    val neighbor: Boolean = false,
) {
    fun toProbe(): ProbeResult = ProbeResult(
        ip = ip, cidr = cidr, region = region, ipv6 = ipv6,
        tcpMs = tcpMs, tlsMs = tlsMs, ttfbMs = ttfbMs, totalMs = totalMs,
        httpStatus = httpStatus, cfPop = cfPop, cfId = cfId, via = via,
        server = server, xCache = xCache, alpn = alpn, tlsVersion = tlsVersion,
        grade = runCatching { Grade.valueOf(grade) }.getOrDefault(Grade.REJECTED),
        reason = runCatching { RejectReason.valueOf(reason) }
            .getOrDefault(RejectReason.UNKNOWN),
        score = score, attempts = attempts, checkedAtMillis = checkedAt,
        port = port, pingMs = pingMs, pingJitterMs = pingJitterMs,
        pingLossPercent = pingLossPercent, neighbor = neighbor,
    )

    companion object {
        fun from(sessionId: Long, r: ProbeResult) = ResultEntity(
            sessionId = sessionId, ip = r.ip, cidr = r.cidr, region = r.region,
            ipv6 = r.ipv6, tcpMs = r.tcpMs, tlsMs = r.tlsMs, ttfbMs = r.ttfbMs,
            totalMs = r.totalMs, httpStatus = r.httpStatus, cfPop = r.cfPop,
            cfId = r.cfId, via = r.via, server = r.server, xCache = r.xCache,
            alpn = r.alpn, tlsVersion = r.tlsVersion, grade = r.grade.name,
            reason = r.reason.name, score = r.score, attempts = r.attempts,
            checkedAt = r.checkedAtMillis, port = r.port, pingMs = r.pingMs,
            pingJitterMs = r.pingJitterMs, pingLossPercent = r.pingLossPercent,
            neighbor = r.neighbor,
        )
    }
}

@Dao
interface ScanDao {
    @Insert suspend fun insertSession(session: SessionEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertResults(results: List<ResultEntity>)

    @Query("UPDATE sessions SET done=:done, candidates=:candidates, status=:status, finishedAt=:finishedAt WHERE id=:id")
    suspend fun updateSession(id: Long, done: Int, candidates: Int, status: String, finishedAt: Long)

    @Query("SELECT * FROM sessions ORDER BY startedAt DESC LIMIT 50")
    fun sessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM results WHERE sessionId=:sessionId ORDER BY score DESC, pingMs IS NULL, pingMs ASC")
    suspend fun results(sessionId: Long): List<ResultEntity>

    @Query("DELETE FROM results WHERE sessionId=:sessionId")
    suspend fun deleteResults(sessionId: Long)

    @Query("DELETE FROM sessions WHERE id=:sessionId")
    suspend fun deleteSession(sessionId: Long)
}

@Database(entities = [SessionEntity::class, ResultEntity::class], version = 5, exportSchema = false)
abstract class ScanDatabase : RoomDatabase() {
    abstract fun dao(): ScanDao

    companion object {
        @Volatile private var instance: ScanDatabase? = null
        fun get(context: Context): ScanDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, ScanDatabase::class.java, "scans.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build().also { instance = it }
        }
    }
}


private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE results ADD COLUMN port INTEGER NOT NULL DEFAULT 443")
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS index_results_sessionId ON results (sessionId)"
        )
    }
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE results ADD COLUMN pingMs INTEGER")
    }
}

private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE results ADD COLUMN pingJitterMs INTEGER")
        db.execSQL("ALTER TABLE results ADD COLUMN pingLossPercent INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE results ADD COLUMN neighbor INTEGER NOT NULL DEFAULT 0")
    }
}
