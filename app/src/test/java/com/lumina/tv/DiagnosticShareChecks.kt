package com.lumina.tv

import com.lumina.tv.diag.DiagnosticShareMode
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.diag.shareDiagnosticFiles
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

internal object DiagnosticShareChecks {
    fun run() {
        val title = "虚构私密影片-87531"
        val user = "private-viewer-86420"
        val token = "unique-token-78931"
        val inputs = linkedMapOf(
            "meta.json" to JSONObject().put("media", JSONObject().put("id", user).put("name", title))
                .put("engine", JSONObject().put("active", "media3")).put(user, 13).toString(),
            "errors.json" to JSONObject().put("id", user).put("errorCode", 2001)
                .put("message", "SSLHandshakeException $title").put("url", "https://private.invalid/Items/$user?api_key=$token&private=98765").toString(),
            "app.log" to "$title viewer=$user token=$token https://private.invalid/Items/$user?private=98765",
            "native-latest.txt" to "SSLHandshakeException $title $user",
            "broken.json" to "{incomplete $title $user",
            "relative.json" to "{\"url\":\"/Videos/source/stream?private=98765&api_key=$token\"}",
        )
        val minimal = shareDiagnosticFiles(inputs, currentToken = token)
        val detail = shareDiagnosticFiles(inputs, DiagnosticShareMode.Detailed, token)
        for (text in minimal.values) for (secret in listOf(title, user, token, "private.invalid", "98765")) check(secret !in text)
        val id = JSONObject(minimal.getValue("meta.json")).getJSONObject("media").getString("id")
        check(JSONObject(minimal.getValue("errors.json")).getString("id") == id)
        check(id in minimal.getValue("app.log"))
        check(JSONObject(minimal.getValue("meta.json")).getJSONObject("engine").getString("active") == "media3")
        check(JSONObject(minimal.getValue("errors.json")).getInt("errorCode") == 2001)
        check("<path>/Items/" in minimal.getValue("errors.json"))
        check("SSLHandshakeException" in minimal.getValue("share-mode.json"))
        check(title in detail.getValue("meta.json") && user in detail.getValue("errors.json"))
        check(detail.values.none { token in it || "?private" in it || "98765" in it })
        val directory = Files.createTempDirectory("diag-minimal-").toFile()
        try {
            val zip = File(directory, "minimal.zip")
            DiagExporter.writeArchive(zip, minimal) { _, _ -> }
            ZipFile(zip).use { archive -> archive.entries().asSequence().forEach { entry ->
                val text = archive.getInputStream(entry).bufferedReader().use { it.readText() }
                check(title !in text && user !in text && token !in text && "98765" !in text)
            } }
        } finally { directory.listFiles()?.forEach { it.delete() }; directory.delete() }
        val dialog = File("src/main/java/com/lumina/tv/ui/components/DiagExportDialog.kt").readText()
        check("var detailed by remember { mutableStateOf(false) }" in dialog)
        check("观看条目使用包内代号" in dialog && "包含片名、条目 ID、路径及日志" in dialog)
    }
}
