package com.lumina.tv

import com.lumina.tv.diag.*
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

internal object DiagnosticTextChecks {
    fun run() {
        val safe = LogRedactor.redact("token=" + "credential".repeat(40_000) + "\n" +
            "\u65e7\u8bc1\u636e\uD83D\uDE00\n".repeat(30_000) + "recent-final-marker\uD83D\uDE00\n")
        for (budget in listOf(0, 1, 80, 128, 1024, 120 * 1024)) {
            val text = boundedDiagnosticText(safe, budget)
            check(text.toByteArray().size <= budget && '\uFFFD' !in text && "credential" !in text)
            if (budget >= 128) check("recent-final-marker\uD83D\uDE00" in text && "omitted" in text)
        }
        val random = java.util.Random(86)
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+-"
        val entropy = buildString { repeat(150_000) { append(alphabet[random.nextInt(alphabet.length)]) } }
        val inputs = linkedMapOf("app.log" to (entropy + "\nrecent-final-marker\n"),
            "meta.json" to JSONObject().put("token", "secret-fixture").toString())
        repeat(5) { inputs["crash-${it + 1}.txt"] = entropy }
        repeat(18) { inputs["secondary-$it.txt"] = entropy }
        val directory = Files.createTempDirectory("diag-text").toFile()
        try {
            for (permissionFailure in listOf(false, true)) {
                val archive = File(directory, "$permissionFailure.zip")
                DiagExporter.writeArchive(archive, inputs) { _, _ -> if (permissionFailure) error("permissions") }
                check(archive.length() < 2 * 1024 * 1024)
                ZipFile(archive).use { zip ->
                    zip.entries().asSequence().forEach { entry ->
                        val text = zip.getInputStream(entry).readBytes().toString(Charsets.UTF_8)
                        check(text.toByteArray().size <= 120 * 1024 && "secret-fixture" !in text)
                        if (entry.name.endsWith(".json")) JSONObject(text)
                    }
                    check("recent-final-marker" in zip.getInputStream(zip.getEntry("app.log")).bufferedReader().readText())
                    check(JSONObject(zip.getInputStream(zip.getEntry("archive-omissions.json")).bufferedReader().readText())
                        .getJSONArray("entries").length() > 0)
                    val permissions = zip.getInputStream(zip.getEntry("archive-permissions.json")).bufferedReader().readText()
                    check((if (permissionFailure) "unknown" else "0660") in permissions)
                }
            }
        } finally { directory.listFiles()?.forEach { it.delete() }; directory.delete() }
    }
}
