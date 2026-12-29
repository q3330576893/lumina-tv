package com.lumina.tv

import com.lumina.tv.data.cacheFactoryForPlayback
import com.lumina.tv.data.playbackCacheKey
import com.lumina.tv.data.playbackContentValidator
import org.json.JSONObject

internal object PlaybackCacheOpeningChecks {
    fun run() {
        var keys = 0
        var opens = 0
        fun factory(limit: Long, hls: Boolean, metadata: JSONObject) =
            cacheFactoryForPlayback(limit, hls, mediaKey = {
                keys++
                playbackCacheKey("server", "user", "item", "source", playbackContentValidator(metadata), 100,
                    "DirectPlay", "https://example.invalid/media", null, null, null, 0L)
            }) {
                opens++
                "factory"
            }

        val validated = JSONObject().put("ETag", "version1")
        check(factory(0, false, validated) == (null to null))
        check(factory(1, true, validated) == (null to null))
        check(keys == 0 && opens == 0)
        check(factory(1, false, JSONObject()) == (null to null))
        check(keys == 1 && opens == 0)
        val (cache, key) = factory(1, false, validated)
        check(cache == "factory" && key?.startsWith("lumina:v2:") == true)
        check(keys == 2 && opens == 1)
    }
}
