package com.lumina.tv

import java.io.File
import java.time.Instant

/** Flush each outcome so a failing suite leaves a useful offline inventory. */
object OfflineSuiteRunner {
    fun run(suites: List<Pair<String, () -> Unit>>, report: File) {
        require(suites.map { it.first }.distinct().size == suites.size)
        report.parentFile.mkdirs()
        report.writeText("suiteId\tstartedUtc\tdurationMs\tresult\n")
        suites.forEachIndexed { index, (id, run) ->
            require('\t' !in id && '\n' !in id)
            val started = Instant.now()
            val clock = System.nanoTime()
            var result = "FAIL"
            println("[${index + 1}/${suites.size}] START $id at $started")
            try {
                run()
                result = "PASS"
            } finally {
                val elapsed = (System.nanoTime() - clock) / 1_000_000
                report.appendText("$id\t$started\t$elapsed\t$result\n")
                println("[${index + 1}/${suites.size}] $result $id (${elapsed}ms)")
            }
        }
    }
}

object OfflineSuiteRunnerChecks {
    fun run() {
        val file = File.createTempFile("offline-suite", ".tsv")
        try {
            val failure = IllegalStateException("injected failure")
            var reached = false
            val result = runCatching {
                OfflineSuiteRunner.run(listOf(
                    "pass" to {}, "fail" to { throw failure }, "unreachable" to { reached = true }
                ), file)
            }
            check(result.exceptionOrNull() === failure && !reached)
            val rows = file.readLines().drop(1).map { it.split('\t') }
            check(rows.map { it[0] to it[3] } == listOf("pass" to "PASS", "fail" to "FAIL"))
            check(rows.all { Instant.parse(it[1]) != null && it[2].toLong() >= 0 })
        } finally { file.delete() }
    }
}
