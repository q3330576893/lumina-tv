package com.lumina.tv

import com.lumina.tv.diag.DiagExporter
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale

internal object ApkDigestChecks {
    fun run() {
        val directory = Files.createTempDirectory("apk-digest").toFile()
        try {
            val fixture = File(directory, "base.apk").apply { writeText("abc") }
            check(DiagExporter.apkSha256(fixture) == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            fixture.writeText("changed bytes")
            check(DiagExporter.apkSha256(fixture) != "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            check(runCatching { DiagExporter.apkSha256(File(directory, "missing")) }.isFailure)
            // Optional local measurement; correctness checks above run even without an assembled APK.
            val apk = File("build/outputs/apk/release/app-release-unsigned.apk")
            if (apk.isFile) {
                val digestMs = mutableListOf<Double>()
                val archiveMs = mutableListOf<Double>()
                var reference: String? = null
                repeat(11) { iteration ->
                    var started = System.nanoTime()
                    val sha = DiagExporter.apkSha256(apk)
                    digestMs += (System.nanoTime() - started) / 1_000_000.0
                    if (reference == null) reference = sha else check(reference == sha)
                    started = System.nanoTime()
                    DiagExporter.writeArchive(File(directory, "sample-$iteration.zip"), mapOf(
                        "meta.json" to JSONObject().put("buildIdentity", JSONObject().put("baseApkSha256", sha)).toString(),
                        "app.log" to ("technical log fixture\n".repeat(8_000) + "recent-marker\n"))) { _, _ -> }
                    archiveMs += (System.nanoTime() - started) / 1_000_000.0
                }
                val independent = MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) }
                check(reference == independent)
                fun numbers(values: List<Double>) = values.joinToString(",") { "%.3f".format(Locale.US, it) }
                println("R-S6 HOST_JDK17 bytes=${apk.length()} sha256Ms=[${numbers(digestMs)}] " +
                    "archiveMs=[${numbers(archiveMs)}] first_read_not_guaranteed_cold=true device_end_to_end=unmeasured cache=false")
            }
        } finally { directory.listFiles()?.forEach { it.delete() }; directory.delete() }
    }
}
