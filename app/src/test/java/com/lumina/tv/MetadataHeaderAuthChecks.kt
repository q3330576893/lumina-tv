package com.lumina.tv

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.metadataHeaderTarget
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CopyOnWriteArrayList

internal object MetadataHeaderAuthChecks {
    fun run() = runBlocking {
        val base = "https://server.invalid/emby"
        val token = "metadata-header-fixture"
        fun clean(target: String, auth: Boolean = true) = metadataHeaderTarget(base, target, token, auth)
        for (path in listOf("/Items", "/Users/u/Views", "/Users/u/Items", "/Users/u/Items/i", "/Users/u/Items/Latest")) {
            check(clean("$base$path?api_key=$token&Fields=Name") == "$base$path?Fields=Name")
        }
        val untouched = listOf(
            "$base/Items/i/Images/Primary?api_key=$token&maxWidth=640",
            "$base/Videos/i/stream?api_key=$token",
            "$base/Videos/i/Subtitles/1/Stream.srt?api_key=$token",
            "$base/Unknown/Metadata?api_key=$token",
            "https://cdn.invalid/emby/Items?api_key=$token",
            "http://server.invalid/emby/Items?api_key=$token",
            "https://server.invalid/other/Items?api_key=$token",
            "$base/Items?api_key=$token&Signature=opaque-signature",
            "$base/Items?api_key=different-token",
            "$base/Items?api_key=$token&api_key=different-token",
        )
        for (target in untouched) check(clean(target) == target)
        val authenticated = "$base/Items?api_key=$token"
        check(clean(authenticated, false) == authenticated)
        val seen = CopyOnWriteArrayList<Pair<String, String?>>()
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                seen += session.uri to session.queryParameterString
                check(session.headers["x-emby-authorization"]?.contains("Token=\"$token\"") == true)
                if (session.parameters.containsKey("api_key")) return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "duplicate key")
                return newFixedLengthResponse(Response.Status.OK, "application/json",
                    if (session.uri.endsWith("/Views")) "{\"Items\":[{\"Id\":\"library\",\"Name\":\"Library\"}]}"
                    else "{\"Id\":\"item\",\"Name\":\"Item\",\"Type\":\"Movie\"}")
            }
        }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
        val client = EmbyClient("http://127.0.0.1:${server.listeningPort}/emby", token, "u")
        try {
            check(client.getViews().single().id == "library")
            check(client.getItem("item")?.id == "item")
            check(seen.map { it.first } == listOf("/emby/Users/u/Views", "/emby/Users/u/Items/item"))
            check(seen.all { it.second?.contains("api_key") != true })
            check(client.imageUrl("item", "image-tag", 480, 320)?.contains("api_key=$token") == true)
        } finally { client.close(); server.stop() }
    }
}
