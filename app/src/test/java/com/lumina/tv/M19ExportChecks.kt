package com.lumina.tv

import com.lumina.tv.diag.DiagExporter
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

object M19ExportChecks {
    fun run() {
        val expected = File("/storage/emulated/0/Download/LuminaTV/lumina-diag-environment-final.zip")
        val collision = File(expected.parentFile, "lumina-diag-environment-final (1).zip")
        val calls = mutableListOf<String>()
        val logs = mutableListOf<String>()
        val result = DiagExporter.completePendingDownload(expected,
            clearPending = { calls += "update=0"; 0 },
            queryPath = { calls += "query"; collision.absolutePath },
            openInput = { calls += "read"; ByteArrayInputStream(byteArrayOf(0x50, 0x4B)) },
            log = logs::add)
        check(result == collision.absoluteFile && ".pending-" !in result.path)
        check(calls == listOf("update=0", "query", "read") && logs.isEmpty())
        val threwAfterPublish = DiagExporter.completePendingDownload(expected,
            clearPending = { throw IOException("provider failed after publication") },
            queryPath = { expected.absolutePath },
            openInput = { ByteArrayInputStream(byteArrayOf(1)) }, log = logs::add)
        check(threwAfterPublish == expected.absoluteFile && logs.size == 1)

        fun failure(path: String?, input: () -> java.io.InputStream?) = runCatching {
            DiagExporter.completePendingDownload(expected, { 0 }, { path }, input, logs::add)
        }.exceptionOrNull().also {
            check(it is IOException && expected.name in it.message.orEmpty())
            check(".pending-" !in it.message.orEmpty())
        }
        val empty = failure(expected.absolutePath) { ByteArrayInputStream(byteArrayOf()) }
        check(empty?.cause is IllegalStateException)
        failure(null) { error("Missing rows must not be opened") }
        failure(expected.absolutePath) { null }
        failure(expected.absolutePath) { throw IOException("/Download/LuminaTV/.pending-123-file.zip") }
        failure(File(expected.parentFile, ".pending-123-${expected.name}").absolutePath) {
            error("Pending paths must not be returned to the UI")
        }
        var closed = false
        DiagExporter.completePendingDownload(expected, { 7 }, { expected.absolutePath }, {
            object : ByteArrayInputStream(byteArrayOf(1)) {
                override fun close() { closed = true; super.close() }
            }
        }, logs::add)
        check(closed)
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        val exporter = root.resolve("src/main/java/com/lumina/tv/diag/DiagExporter.kt").readText()
        check("check(resolver.update" !in exporter && "resolver.openInputStream(uri)" in exporter)
        check(exporter.indexOf("IS_PENDING, 0") < exporter.indexOf("resolver.query(uri"))
        val dialog = root.resolve("src/main/java/com/lumina/tv/ui/components/DiagExportDialog.kt").readText()
        check("resultPath = file.absolutePath" in dialog && "已保存到 \${resultPath.orEmpty()}" in dialog)
        println("M19-3 PASS update=0/readable succeeds; update exception/readable succeeds; collision final path retained; size=0/missing/null/IO/pending failures name final ZIP; streams closed")
    }
}
