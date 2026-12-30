package com.lumina.tv

import com.lumina.tv.data.TmdbClient
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

object MetadataChecks {
    fun run() = runBlocking {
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
            check(JSONObject(TmdbClient.externalLinkDiagnosticSnapshot()).getString("status") == "unconfigured")
            check(TmdbClient.lastRequestFailure == null)
        }
    }
}
