package com.lumina.tv

import com.lumina.tv.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

internal object ExternalLinkEvidenceChecks {
    fun run() = runBlocking {
        val store = ExternalLinkEvidenceStore(2)
        val cache = NullableRequestCache<String>(60_000, 4)
        suspend fun lookup(item: String, tmdbId: String) {
            val cached = cache.getResult(item) { MetadataResult(tmdbId) }
            val binding = externalLinkBinding("account", item)
            val result = TmdbClient.ExternalLinkResult("query-$item", TmdbClient.ExternalLinks(null, cached.value, null),
                JSONObject().put("queryIdentity", "query-$item").put("tmdbId", cached.value)
                    .put("cacheHit", cached.cacheHit).toString())
            store.record(binding, result)
            check(JSONObject(store.snapshot(binding)).getString("queryIdentity") == result.queryIdentity)
        }
        lookup("A", "111"); lookup("B", "222"); lookup("A", "must-not-load")
        val a = store.snapshot(externalLinkBinding("account", "A"))
        check(JSONObject(a).getString("tmdbId") == "111" && JSONObject(a).getBoolean("cacheHit"))
        check("222" !in a && "111" !in store.snapshot(externalLinkBinding("account", "C")))
        check(JSONObject(store.snapshot(externalLinkBinding("other-account", "A"))).getString("status") == "unknown")
        lookup("C", "333")
        check(JSONObject(store.snapshot(externalLinkBinding("account", "B"))).getString("status") == "unknown")
        // Real provider-only route returns result and evidence together without any remote request.
        val resolved = TmdbClient.externalLinksWithEvidence("real-fixture", "A", "Movie", "private-title", 2026, "tt1", "42", null)
        check(resolved.links?.tmdbId == "42" && "private-title" !in resolved.diagnosticJson)
        check(TmdbClient.externalLinkDiagnosticSnapshot("real-fixture", "A") == resolved.diagnosticJson)
        check(JSONObject(TmdbClient.externalLinkDiagnosticSnapshot("real-fixture", "C")).getString("status") == "unknown")
        check(!JSONObject(resolved.diagnosticJson).getBoolean("cacheHit"))
    }
}
