package com.luxpower.widget.data.repository

import android.content.Context
import com.luxpower.widget.BatteryWidgetProvider
import com.luxpower.widget.data.local.AppStore
import com.luxpower.widget.data.remote.ScheduleParsers
import com.luxpower.widget.domain.ErrorMapper
import com.luxpower.widget.domain.ScheduleSnapshot
import com.luxpower.widget.domain.ScheduleSourceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

data class ScheduleUiState(
    val snapshot: ScheduleSnapshot? = null,
    val errorMessage: String? = null,
    val isRefreshing: Boolean = false
)

/**
 * Outage-schedule access with provider fallback and an HTTP cache
 * (ETag / If-None-Match). Cache survives process death in AppStore.
 */
class ScheduleRepository(private val appContext: Context) {

    private val mutex = Mutex()

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(ScheduleUiState(snapshot = cached()))
    val state: StateFlow<ScheduleUiState> = _state.asStateFlow()

    fun cached(): ScheduleSnapshot? {
        val json = AppStore.getScheduleCacheJson(appContext) ?: return null
        return ScheduleParsers.parseNormalized(json)
    }

    suspend fun refreshSchedule(force: Boolean = true): Result<ScheduleSnapshot> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val cachedSnapshot = cached()
                val fetchedAt = AppStore.getScheduleFetchedAtEpochMs(appContext)
                if (!force && cachedSnapshot != null && fetchedAt > 0 &&
                    System.currentTimeMillis() - fetchedAt < STALE_MS
                ) {
                    _state.value = ScheduleUiState(snapshot = cachedSnapshot)
                    return@withLock Result.success(cachedSnapshot)
                }

                _state.value = _state.value.copy(isRefreshing = true)

                try {
                    val snapshot = fetchWithFallback()
                    AppStore.saveScheduleCache(
                        appContext,
                        ScheduleParsers.serializeNormalized(snapshot),
                        snapshot.fetchedAtEpochMs
                    )
                    _state.value = ScheduleUiState(snapshot = snapshot)
                    BatteryWidgetProvider.updateAllWidgets(appContext)
                    Result.success(snapshot)
                } catch (e: Exception) {
                    val userError = ErrorMapper.fromThrowable(e)
                    _state.value = ScheduleUiState(
                        snapshot = cachedSnapshot,
                        errorMessage = userError.message,
                        isRefreshing = false
                    )
                    if (cachedSnapshot != null) {
                        Result.failure(UserErrorException(userError))
                    } else {
                        Result.failure(UserErrorException(userError))
                    }
                }
            }
        }

    suspend fun refreshScheduleIfStale(): Result<ScheduleSnapshot> = refreshSchedule(force = false)

    private fun fetchWithFallback(): ScheduleSnapshot {
        val mode = AppStore.getScheduleSourceMode(appContext)
        val group = AppStore.getScheduleGroup(appContext)
        val now = System.currentTimeMillis()
        var lastError: Exception? = null

        val attempts: List<() -> ScheduleSnapshot> = when (mode) {
            ScheduleSourceMode.AUTO -> listOf(
                { fetchYasno(group, now) },
                { fetchMirror(MIRROR_URL, group, now, "mirror") }
            )
            ScheduleSourceMode.MIRROR_ONLY -> listOf(
                { fetchMirror(MIRROR_URL, group, now, "mirror") }
            )
            ScheduleSourceMode.CUSTOM_URL -> listOf(
                {
                    val url = AppStore.getScheduleCustomUrl(appContext).trim()
                    if (url.isBlank()) throw IOException("Не задано URL джерела графіка")
                    fetchMirror(url, group, now, "custom")
                }
            )
        }

        for (attempt in attempts) {
            try {
                return attempt()
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Немає доступного джерела графіка")
    }

    private fun fetchYasno(group: String, now: Long): ScheduleSnapshot {
        val url = YASNO_URL
        val (body, etag) = fetchText(url)
        val root = JSONObject(body)
        val snapshot = ScheduleParsers.parseYasnoBlackout(root, group, now)
        AppStore.saveScheduleHttpCache(appContext, url, etag, body, "yasno")
        return snapshot
    }

    private fun fetchMirror(url: String, group: String, now: Long, source: String): ScheduleSnapshot {
        val (body, etag) = fetchText(url)
        val root = JSONObject(body)
        val weekday = LocalDate.now().dayOfWeek.value // 1=Mon .. 7=Sun
        val parsed = ScheduleParsers.parseMirror(root, group, now, weekday)
        AppStore.saveScheduleHttpCache(appContext, url, etag, body, "mirror")
        return if (source == "custom") parsed.copy(source = "custom") else parsed
    }

    /** Returns body + ETag; on 304 serves the cached body for this URL. */
    private fun fetchText(url: String): Pair<String, String?> {
        val etag = AppStore.getScheduleEtag(appContext, url)
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
        if (!etag.isNullOrBlank()) builder.header("If-None-Match", etag)

        client.newCall(builder.build()).execute().use { response ->
            if (response.code == 304) {
                val cachedBody = AppStore.getScheduleBody(appContext, url)
                    ?: throw IOException("Сервер повернув 304 без кешу")
                return cachedBody to etag
            }
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            if (body.isBlank()) throw IOException("Порожня відповідь джерела графіка")
            return body to response.header("ETag")
        }
    }

    companion object {
        const val YASNO_URL =
            "https://app.yasno.ua/api/blackout-service/public/shutdowns/regions/3/dsos/301/planned-outages"
        const val MIRROR_URL =
            "https://raw.githubusercontent.com/uapowerguardkit/outage-data-ua/main/data/dnipro.json"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private const val STALE_MS = 50 * 60 * 1000L
    }
}
