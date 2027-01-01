package com.lumina.tv

import com.lumina.tv.data.TmdbClient
import com.lumina.tv.data.MetadataResult
import com.lumina.tv.data.NullableRequestCache
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

object MetadataChecks {
    fun run() = runBlocking {
        for (capacity in listOf(200, 300)) {
            var now = 0L
            val cache = NullableRequestCache<String>(60_000, capacity, successTtlMs = 10_000) { now }
            repeat(capacity) { cache.getOrLoad("$it") { "v" } }
            check(cache.getOrLoad("0") { error("hot") } == "v")
            cache.getOrLoad("extra") { "extra" }
            check(cache.getOrLoad("0") { error("whole cache evicted") } == "v")
            check(cache.getOrLoad("1") { "reload" } == "reload")
            cache.getResult("offline") { MetadataResult(null, failed = true) }
            cache.getOrLoad("empty") { null }
            now = 4_999
            check(cache.getResult("offline") { error("backoff") }.failed)
            now++
            check(cache.getOrLoad("offline") { "online" } == "online")
            check(cache.getOrLoad("empty") { error("negative expired early") } == null)
            now = 10_000
            check(cache.getOrLoad("0") { "fresh" } == "fresh")
        }
        check(TmdbClient.needsExternalIds(" ") && !TmdbClient.needsExternalIds("tt1"))
        val complete = TmdbClient.ExternalLinks("tt1", "2", null)
        check(TmdbClient.externalLinks("Movie", "test", null, "tt1", "2", null) == complete)
        if (!TmdbClient.configured) {
            check(TmdbClient.lookup("Movie", "test", null) == null)
            check(TmdbClient.lookupHero("Series", "test", 2026, "test2") == null)
            check(TmdbClient.externalIds("Series", "2") == null)
            check(TmdbClient.externalLinks("Series", "test", null, null, "2", "3") ==
                TmdbClient.ExternalLinks(null, "2", "3"))
            check(TmdbClient.externalLinks("Movie", "test", null, null, null, null) == null)
            val unconfigured = TmdbClient.externalLinksWithEvidence("fixture-account", "fixture-item", "Movie", "test", null, null, null, null)
            check(JSONObject(unconfigured.diagnosticJson).getString("status") == "unconfigured")
            check(JSONObject(TmdbClient.externalLinkDiagnosticSnapshot()).getString("status") == "unknown")
            check(TmdbClient.lastRequestFailure == null)
        }
    }
}
