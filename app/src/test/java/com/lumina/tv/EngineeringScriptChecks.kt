package com.lumina.tv

import java.io.File
import java.util.concurrent.TimeUnit

object EngineeringScriptChecks {
    fun run(script: String) {
        val root = if (File("src/main").isDirectory) File("..").canonicalFile else File(".").canonicalFile
        val python = System.getenv("PYTHON_CMD") ?: if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
        val log = File.createTempFile("engineering-check", ".log")
        val process = ProcessBuilder(python, "scripts/$script").directory(root)
            .redirectErrorStream(true).redirectOutput(log).apply {
                environment()["PYTHONDONTWRITEBYTECODE"] = "1"
            }.start()
        try {
            check(process.waitFor(60, TimeUnit.SECONDS)) { "$script timed out" }
            check(process.exitValue() == 0) { "$script failed:\n${log.readText()}" }
        } finally {
            if (process.isAlive) process.destroyForcibly()
            log.delete()
        }
    }
}
