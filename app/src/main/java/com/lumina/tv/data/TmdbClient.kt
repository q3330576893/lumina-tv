package com.lumina.tv.data

import com.lumina.tv.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import com.lumina.tv.diag.NetLog
import com.lumina.tv.diag.PageLog
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Language rank is independent of response order; ties have a stable path order. */
internal fun preferredTmdbLogoPath(logos: org.json.JSONArray): String? =
    (0 until logos.length()).mapNotNull { index ->
        val logo = logos.optJSONObject(index) ?: return@mapNotNull null
        val file = logo.optString("file_path", "").trim()
            .takeIf { it.isNotEmpty() && it != "null" } ?: return@mapNotNull null
        val language = logo.optString("iso_639_1", "").trim()
            .replace('_', '-').substringBefore('-').lowercase(java.util.Locale.ROOT)
        val rank = when (language) { "zh", "cn" -> 0; "en" -> 1; else -> 2 }
        rank to file
    }.minWithOrNull(compareBy<Pair<Int, String>> { it.first }.thenBy { it.second })?.second

internal fun tmdbExternalCacheIsFresh(cachedAtMs: Long, nowMs: Long, ttlMs: Long): Boolean =
    nowMs >= cachedAtMs && nowMs - cachedAtMs < ttlMs

/** Only top-level Movie/Series IDs belong to these TMDB namespaces. */
internal fun tmdbMediaPath(type: String): String? = when (type) {
    "Movie" -> "movie"
    "Series" -> "tv"
    else -> null
}

/** Episode IDs and air years must never be reused as their parent show's identity. */
internal suspend fun resolveTmdbMetadataItem(
    item: MediaItem,
    loadSeries: suspend (String) -> MediaItem?,
): MediaItem? {
    if (tmdbMediaPath(item.type) != null) return item
    if (item.type != "Episode") return null
    val seriesId = item.seriesId?.takeIf(String::isNotBlank) ?: return null
    return catchingRequest { loadSeries(seriesId) }.getOrNull()
        ?.takeIf { it.id == seriesId && it.type == "Series" }
}

/**
 * TMDB 元数据补充：评分 + 透明标题图（logo）。
 * 主用 api.tmdb.org（国内可达性更好），超时短，任何失败静默返回 null，不影响主流程。
 * 结果按「类型|名字|年份」进程内缓存，避免轮播反复请求。
 */
object TmdbClient {

    private const val METADATA_CALL_TIMEOUT_MS = 8_000L

    internal val configured get() = BuildConfig.TMDB_API_KEY.isNotBlank()

    // Detail links and ratings consume IMDb and TMDB. Preserve any supplied TVDB ID too.
    internal fun needsExternalIds(imdbId: String?) = imdbId.isNullOrBlank()

    data class ExternalIds(val imdbId: String?, val tvdbId: String?)

    data class ExternalLinks(val imdbId: String?, val tmdbId: String?, val tvdbId: String?)

    data class TmdbInfo(
        val rating: Double?,
        val posterUrl: String?,
        val logoUrl: String? = null,
        val backdropUrl: String? = null,
    )


    private val http: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(luminaUserAgentInterceptor())
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    private val lookupCache = NullableRequestCache<TmdbInfo>(missTtlMs = 60_000L, maxEntries = 200)
    private val externalIdsCache = NullableRequestCache<ExternalIds>(300_000L, 200)
    private val searchCache = NullableRequestCache<String>(300_000L, 200)
    @Volatile var lastRequestFailure: String? = null
        private set
    data class ExternalLinkResult(val queryIdentity: String, val links: ExternalLinks?, val diagnosticJson: String)
    private val externalEvidence = ExternalLinkEvidenceStore()

    fun externalLinkDiagnosticSnapshot(accountScope: String? = null, itemId: String = ""): String =
        externalEvidence.snapshot(externalLinkBinding(accountScope, itemId))

    suspend fun externalLinks(
        type: String, title: String, year: Int?, embyImdbId: String?, embyTmdbId: String?, embyTvdbId: String?,
    ): ExternalLinks? = externalLinksWithEvidence(null, "", type, title, year, embyImdbId, embyTmdbId, embyTvdbId).links

    /** Resolve missing provider IDs for a detail item without blocking its first render. */
    suspend fun externalLinksWithEvidence(
        accountScope: String?,
        itemId: String,
        type: String,
        title: String,
        year: Int?,
        embyImdbId: String?,
        embyTmdbId: String?,
        embyTvdbId: String?,
    ): ExternalLinkResult = withThirdPartyMetadataContext(METADATA_CALL_TIMEOUT_MS) {
        val binding = externalLinkBinding(accountScope, itemId)
        val queryIdentity = stableCacheDigest("tmdb-query-v1", binding.orEmpty(), type, title, year.toString(),
            embyImdbId.orEmpty(), embyTmdbId.orEmpty(), embyTvdbId.orEmpty())
        fun observed(links: ExternalLinks?, diagnostic: JSONObject): ExternalLinkResult {
            val evidence = ExternalLinkResult(queryIdentity, links,
                diagnostic.put("queryIdentity", queryIdentity).toString())
            externalEvidence.record(binding, evidence)
            return evidence
        }
        if (tmdbMediaPath(type) == null) return@withThirdPartyMetadataContext observed(null,
            JSONObject().put("status", "not_applicable").put("cacheHit", false))
        val local = ExternalLinks(embyImdbId?.takeIf(String::isNotBlank),
            embyTmdbId?.takeIf(String::isNotBlank), embyTvdbId?.takeIf(String::isNotBlank))
        if (!configured || (local.tmdbId != null && !needsExternalIds(local.imdbId))) {
            val diagnostic = JSONObject().put("cacheHit", false)
                .put("status", if (configured) "emby_provider_ids" else "unconfigured")
                .put("tmdbId", local.tmdbId ?: JSONObject.NULL)
                .put("imdbId", local.imdbId ?: JSONObject.NULL)
                .put("tvdbId", local.tvdbId ?: JSONObject.NULL)
            return@withThirdPartyMetadataContext observed(
                local.takeIf { it.imdbId != null || it.tmdbId != null || it.tvdbId != null }, diagnostic)
        }
        // Cache the remote steps independently so local IDs cannot mask a failed lookup.
        val search = if (local.tmdbId == null && title.isNotBlank()) {
            searchCache.getResult("$type|$title|${year ?: 0}") { searchTmdbId(type, title, year) }
        } else null
        val searchResult = search?.value
        val tmdbId = local.tmdbId ?: searchResult
        currentCoroutineContext().ensureActive()
        val ids = tmdbId?.takeIf { needsExternalIds(local.imdbId) }?.let { loadExternalIds(type, it) }
        val external = ids?.value
        val result = ExternalLinks(
            imdbId = embyImdbId?.takeIf(String::isNotBlank) ?: external?.imdbId,
            tmdbId = tmdbId,
            tvdbId = embyTvdbId?.takeIf(String::isNotBlank) ?: external?.tvdbId,
        ).takeIf { it.imdbId != null || it.tmdbId != null || it.tvdbId != null }
        currentCoroutineContext().ensureActive()
        val diagnostic = JSONObject()
            .put("cacheHit", search?.cacheHit == true || ids?.cacheHit == true)
            .put("searchCacheHit", search?.cacheHit ?: JSONObject.NULL)
            .put("externalIdsCacheHit", ids?.cacheHit ?: JSONObject.NULL)
            .put("tmdbId", tmdbId ?: JSONObject.NULL)
            .put("tmdbSearch", when {
                !embyTmdbId.isNullOrBlank() -> "emby_provider_id"
                searchResult != null -> "matched"
                title.isBlank() -> "empty_title"
                search?.failed == true -> "request_failed"
                else -> "no_results"
            })
            .put("externalIds", when {
                !needsExternalIds(local.imdbId) -> "not_requested"
                ids?.failed == true -> "request_failed"
                tmdbId != null && external != null -> "matched"
                tmdbId == null -> "not_requested"
                else -> "no_external_ids"
            })
            .put("imdbId", result?.imdbId ?: JSONObject.NULL)
            .put("tvdbId", result?.tvdbId ?: JSONObject.NULL)
        observed(result, diagnostic)
    }

    private suspend fun searchTmdbId(type: String, title: String, year: Int?): MetadataResult<String> {
        val path = tmdbMediaPath(type) ?: return MetadataResult(null)
        val isTv = path == "tv"
        val url = buildString {
            append("https://api.tmdb.org/3/search/").append(path)
            append("?query=").append(URLEncoder.encode(title, "UTF-8"))
            if (year != null && year in 1900..2100) {
                append("&").append(if (isTv) "first_air_date_year" else "year").append("=").append(year)
            }
            append("&api_key=").append(BuildConfig.TMDB_API_KEY)
        }
        val results = getJson(url)?.optJSONArray("results") ?: return MetadataResult(null, failed = true)
        if (results.length() == 0) return MetadataResult(null)
        val id = results.optJSONObject(0)?.optLong("id", 0L)?.takeIf { it > 0 }?.toString()
        return MetadataResult(id, failed = id == null)
    }

    suspend fun externalIds(type: String, tmdbId: String): ExternalIds? = withThirdPartyMetadataContext(METADATA_CALL_TIMEOUT_MS) {
        loadExternalIds(type, tmdbId).value
    }

    private suspend fun loadExternalIds(type: String, tmdbId: String): MetadataResult<ExternalIds> {
        if (!configured) return MetadataResult(null)
        val path = tmdbMediaPath(type) ?: return MetadataResult(null)
        val numericId = tmdbId.toLongOrNull()?.takeIf { it > 0 } ?: return MetadataResult(null)
        return externalIdsCache.getResult("$path|$numericId") {
            val json = getJson("https://api.tmdb.org/3/$path/$numericId/external_ids?api_key=${BuildConfig.TMDB_API_KEY}")
            if (json == null || (!json.has("imdb_id") && !json.has("tvdb_id"))) {
                return@getResult MetadataResult(null, failed = true)
            }
            val ids = ExternalIds(
                imdbId = json.optString("imdb_id").takeIf { it.isNotBlank() && it != "null" },
                tvdbId = json.optLong("tvdb_id", 0L).takeIf { it > 0 }?.toString(),
            )
            MetadataResult(ids.takeIf { it.imdbId != null || it.tvdbId != null })
        }
    }

    /** 按名称(+年份)搜索，返回首个匹配；带进程内缓存。 */
    suspend fun lookup(type: String, name: String, year: Int?): TmdbInfo? = withThirdPartyMetadataContext(METADATA_CALL_TIMEOUT_MS) {
        if (tmdbMediaPath(type) == null) return@withThirdPartyMetadataContext null
        if (!configured) return@withThirdPartyMetadataContext null
        val key = "$type|$name|${year ?: 0}"
        lookupCache.getResult(key) { request(type, name, year) }.value
    }

    suspend fun lookupHero(type: String, name: String, year: Int?, originalTitle: String?): TmdbInfo? =
        withThirdPartyMetadataContext(METADATA_CALL_TIMEOUT_MS) {
        if (tmdbMediaPath(type) == null) return@withThirdPartyMetadataContext null
        if (!configured) return@withThirdPartyMetadataContext null
        val attempts = buildList {
            add(name to year)
            if (year != null) add(name to null)
            if (!originalTitle.isNullOrBlank() && originalTitle != name) {
                add(originalTitle to year)
                if (year != null) add(originalTitle to null)
            }
        }.distinct()
        var result: TmdbInfo? = null
        for ((query, queryYear) in attempts) {
            currentCoroutineContext().ensureActive()
            result = lookup(type, query, queryYear)
            if (result?.backdropUrl != null) break
        }
        currentCoroutineContext().ensureActive()
        PageLog.add("tmdbHero name=${name.take(48)} hit=${if (result != null) 1 else 0} backdrop=${if (result?.backdropUrl != null) 1 else 0}")
        result
    }

    private suspend fun request(type: String, name: String, year: Int?): MetadataResult<TmdbInfo> {
        val path = tmdbMediaPath(type) ?: return MetadataResult(null)
        val isTv = path == "tv"
        val sb = StringBuilder("https://api.tmdb.org/3/search/").append(path)
            .append("?query=").append(URLEncoder.encode(name, "UTF-8"))
            .append("&language=zh-CN&api_key=").append(BuildConfig.TMDB_API_KEY)
        if (year != null && year in 1900..2100) {
            sb.append("&").append(if (isTv) "first_air_date_year" else "year").append("=").append(year)
        }
        val arr = getJson(sb.toString())?.optJSONArray("results") ?: return MetadataResult(null, failed = true)
        if (arr.length() == 0) return MetadataResult(null)
        val first = arr.optJSONObject(0) ?: return MetadataResult(null, failed = true)
        val id = first.optInt("id", 0)
        if (id <= 0) return MetadataResult(null, failed = true)
        val avg = first.optDouble("vote_average", 0.0)
        val poster = first.optString("poster_path", "")
        val backdrop = first.optString("backdrop_path", "")
        currentCoroutineContext().ensureActive()
        val logo = fetchLogo(path, id)
        return MetadataResult(TmdbInfo(
            rating = if (avg > 0) avg else null,
            posterUrl = if (poster.isNotBlank()) "https://image.tmdb.org/t/p/w500$poster" else null,
            logoUrl = logo.value,
            backdropUrl = if (backdrop.isNotBlank()) "https://image.tmdb.org/t/p/w1280$backdrop" else null,
        ), failed = logo.failed)
    }

    /** 取中文优先的透明标题图，其次英文，最后任意。 */
    private suspend fun fetchLogo(path: String, id: Int): MetadataResult<String> {
        val url = "https://api.tmdb.org/3/$path/$id/images?api_key=${BuildConfig.TMDB_API_KEY}"
        val logos = getJson(url)?.optJSONArray("logos") ?: return MetadataResult(null, failed = true)
        return MetadataResult(preferredTmdbLogoPath(logos)?.let { "https://image.tmdb.org/t/p/w500$it" })
    }

    private suspend fun getJson(url: String): JSONObject? {
        currentCoroutineContext().ensureActive()
        val started = System.currentTimeMillis()
        val req = try {
            Request.Builder().url(url).header("User-Agent", LuminaUserAgent.VALUE).build()
        } catch (failure: Exception) {
            lastRequestFailure = "request_error:${failure.javaClass.simpleName}"
            NetLog.add(started, "GET", url, System.currentTimeMillis() - started, null, failure.javaClass.simpleName)
            return null
        }
        return try {
            http.readCancellable(req) { resp ->
                NetLog.add(started, req.method, url, System.currentTimeMillis() - started, resp.code, if (resp.isSuccessful) null else "HTTP")
                if (!resp.isSuccessful) {
                    lastRequestFailure = "http_${resp.code}"
                    return@readCancellable null
                }
                val body = resp.readJsonText()
                lastRequestFailure = null
                JSONObject(body)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            lastRequestFailure = if (failure is java.net.SocketTimeoutException) "timeout" else "request_error:${failure.javaClass.simpleName}"
            NetLog.add(started, "GET", url, System.currentTimeMillis() - started, null, failure.javaClass.simpleName)
            null
        }
    }
}

/** Ephemeral, bounded same-item evidence. No title, credential or persistent viewing history. */
internal fun externalLinkBinding(accountScope: String?, itemId: String): String? =
    if (accountScope.isNullOrBlank() || itemId.isBlank()) null
    else stableCacheDigest("tmdb-external-v1", accountScope, itemId)

internal class ExternalLinkEvidenceStore(private val capacity: Int = 32) {
    private val results = LinkedHashMap<String, TmdbClient.ExternalLinkResult>()
    @Synchronized fun record(binding: String?, result: TmdbClient.ExternalLinkResult) {
        if (binding == null) return
        results.remove(binding)
        results[binding] = result
        while (results.size > capacity) results.remove(results.keys.first())
    }
    @Synchronized fun snapshot(binding: String?): String = binding?.let { results[it]?.diagnosticJson }
        ?: JSONObject().put("status", "unknown").put("reason", "no matching item evidence")
            .put("cacheHit", JSONObject.NULL).toString()
}
