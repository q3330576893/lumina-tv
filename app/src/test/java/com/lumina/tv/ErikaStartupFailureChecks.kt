package com.lumina.tv

import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.erika.*
import org.json.JSONObject
import java.io.File
import java.util.regex.PatternSyntaxException

/** S-1 JVM regressions. Android ICU/release playback remains a device acceptance check. */
internal object ErikaStartupFailureChecks {
    fun run() {
        looperNames()
        observationIsolation()
        controlTiming()
        snapshots()
    }

    private fun looperNames() {
        // The old expression is accepted on desktop JVM. Compare its groups with the escaped implementation.
        val legacy = Regex("""}\s+([A-Za-z_$][\w.$]*)(?:@[\da-fA-F]+)?(?=:\s*-?\d+$)""")
        val handler = Regex("""Handler\s*\(([A-Za-z_$][\w.$]*)\)""")
        val names = LooperDispatchNames()
        for (line in listOf(
            ">>>>> Dispatching to Handler (android.os.Handler) {1a2b} android.view.Choreographer\$FrameDisplayEventReceiver@abcdef: 0",
            ">>>>> Dispatching to Handler (android.app.ActivityThread\$H) {ab12} null: 159",
            ">>>>> Dispatching to Handler (android.os.Handler) {a1} com.example.Work\$1: -10",
            ">>>>> Dispatching to Handler (android.os.Handler) {a1} x0.V@abc: 0",
            ">>>>> Dispatching to Handler (android.os.Handler) {a1} : 0",
            ">>>>> Dispatching to Handler (android.os.Handler) {a1} https://secret/?token=private: 0",
            ">>>>> Dispatching to Handler (android.os.Handler) {a1} com.example." + "A".repeat(200) + ": 0",
        )) {
            val old = legacy.find(line)?.groupValues?.get(1)?.takeUnless { it == "null" }
                ?: handler.find(line)?.groupValues?.get(1) ?: "Handler"
            check(names.extract(line) == old.take(96))
        }
        val root = File(if (File("src").exists()) "src/main/java/com/lumina/tv/player/erika" else
            "app/src/main/java/com/lumina/tv/player/erika")
        val startup = root.resolve("ErikaStartup.kt").readText()
        check("Regex(" !in startup && "private val handlerName" !in startup)
        val extraction = root.resolve("LooperDispatchNames.kt").readText()
        check("Regex(\"\"\"\\}\\s+" in extraction && extraction.split("by lazy").size == 3)
        val policy = root.resolve("ErikaFailurePolicy.kt").readText()
        check("= Regex(" !in policy && policy.split("= ErikaSafeRegex(").size == 11)
        val bad = ErikaSafeRegex("[")
        repeat(2) { check(bad.find("secret") == null && !bad.containsMatchIn("secret")) }
        check(bad.replaceIn("title secret https://host/?token=secret", "*") == "<redacted>")
    }

    private fun observationIsolation() {
        val recorder = ErikaFailureRecorder { 123L }.apply { stage = ErikaStage.INIT_CONTROLS }
        var notifications = 0
        recorder.onFirst = { notifications++; error("optional logger failed") }
        var attempts = 0
        val tasks = MainThreadLongTasks(recorder) {
            attempts++
            throw ExceptionInInitializerError(PatternSyntaxException("private title", "https://host/?token=secret", 0))
        }
        repeat(3) {
            tasks.line(">>>>> Dispatching to Handler (android.os.Handler) {1a} x0.V: 0", 10)
            tasks.line("<<<<< Finished to Handler", 61)
        }
        check(attempts == 1 && tasks.entries.length() == 0)
        val first = checkNotNull(recorder.first)
        check(first.kind == ErikaFailureKind.CLASS_LOAD && first.stage == ErikaStage.INIT_CONTROLS)
        check(first.source == "Looper.Printer" && first.observedAtMs == 123L)
        recorder.observeFailure(NoClassDefFoundError("u3.b0"), "initializeControls", "worker.guarded")
        check(recorder.first === first && notifications == 1)
        check(elapsedMs(10, 61) == 51L && elapsedMs(61, 10) == null)
        check(readErikaStutter(JSONObject("""{"stats":{"lateDrops":4},"jitter":0.5}""")).lateDrops == 4L)
        val startup = ErikaStartup(0, recorder)
        startup.observe(ErikaOpenProbe(openAtMs = 10, openReturnedAtMs = 61), 0, null)
        check(startup.json.getLong("openMs") == 51L)
        check(startup.json.getJSONObject("firstFailure").getString("source") == "Looper.Printer")
        val parsed = ErikaFailureRecorder { 200L }
        check(parseDiagnostics("{".toByteArray(), parsed) == null)
        check(parsed.first?.source == "diagnostics.parse")
    }

    private fun controlTiming() {
        val original = VerifyError("original control failure")
        for (clockFails in listOf(false, true)) {
            var ticks = 0
            val thrown = runCatching {
                measureErikaControls({ if (++ticks == 2 && clockFails) error("clock failed") else ticks.toLong() },
                    { error("observer failed") }) { throw original }
            }.exceptionOrNull()
            check(thrown === original)
        }
        check(measureErikaControls({ error("clock unavailable") }, { error("observer failed") }) { 7 } == 7)
        var measured: Long? = null
        var now = 10L
        check(measureErikaControls({ now }, { measured = it }) { now = 37; 9 } == 9 && measured == 27L)
    }

    private fun snapshots() {
        fun capture(error: Throwable) = ErikaExceptionSnapshot.capture(error, "initializeControls", "worker.guarded",
            ErikaStage.INIT_CONTROLS, 100L)
        for (error in listOf(NoClassDefFoundError("u3.b0"), ExceptionInInitializerError(IllegalArgumentException("private title")),
            VerifyError("HTTP 503 timed out"), LinkageError("TLS error"), object : LinkageError("network") {})) {
            val snapshot = capture(error)
            val classified = classifyErikaFailure(ErikaStage.INIT_CONTROLS,
                ErikaState.Error("HTTP 503 timeout", ErikaNative.PANIC, "initializeControls", httpStatus = 503, exception = snapshot))
            check(classified.kind == ErikaFailureKind.CLASS_LOAD)
            check(classified.kind.pathReason == PlaybackFailureReason.INITIALIZATION && classified.exception === snapshot)
        }
        val native = capture(UnsatisfiedLinkError("HTTP 503"))
        check(classifyErikaFailure(ErikaStage.INIT_CONTROLS, ErikaState.Error("timeout", exception = native)).kind ==
            ErikaFailureKind.ENGINE_INITIALIZATION)
        check(classifyErikaFailure(ErikaStage.OPEN, "NoClassDefFoundError: u3.b0").kind == ErikaFailureKind.CLASS_LOAD)
        val dirty = PatternSyntaxException("private title Bearer credential", "https://user:pass@host/path?token=secret", 3)
        dirty.stackTrace = Array(20) { StackTraceElement("com.example.Type", "method", "private title", it) }
        val init = ExceptionInInitializerError(dirty)
        val recorder = ErikaFailureRecorder { 50L }
        val first = recorder.record(init, "extract", "Looper.Printer", ErikaStage.OPEN)
        val later = recorder.record(NoClassDefFoundError("u3.b0"), "initializeControls", "worker.guarded", ErikaStage.INIT_CONTROLS)
        dirty.stackTrace = emptyArray()
        check(first.causes.single().stackFrames.size == 8 && first.causes.single().stackTruncated)
        check(runCatching { (first.causes as MutableList).clear() }.isFailure)
        val phases = JSONObject()
        val failure = classifyErikaFailure(ErikaStage.INIT_CONTROLS,
            ErikaState.Error("class load", operation = "initializeControls", exception = later)).copy(firstFailure = first)
        val frozen = checkNotNull(freezeErikaFailure(phases, "source", 7, ErikaStage.INIT_CONTROLS, failure,
            "https://host/path?token=secret", emptySet(), 0, ErikaOpenProbe(), 100, "{}"))
        val json = JSONObject(frozen)
        check(json.getString("stage") == "INIT_CONTROLS" && json.getString("kind") == "CLASS_LOAD")
        check(json.getJSONObject("exception").getString("exceptionClass") == "java.lang.NoClassDefFoundError")
        check(json.getJSONObject("firstFailure").getString("exceptionClass") == "java.lang.ExceptionInInitializerError")
        check(json.getJSONObject("firstFailure").getJSONArray("causes").getJSONObject(0).getBoolean("stackTruncated"))
        val timeline = com.lumina.tv.player.failureTimeline(1, 100, phases, JSONObject(), null)
        check(timeline.getJSONObject("stageDurationsMs").getJSONObject("erikaFailure")
            .getJSONObject("firstFailure").getString("source") == "Looper.Printer")
        val exported = JSONObject(com.lumina.tv.diag.LogRedactor.redactJson(json.toString()))
        check(exported.getJSONObject("firstFailure").getString("exceptionClass") == "java.lang.ExceptionInInitializerError")
        check(frozen.length < 12000 && listOf("private title", "credential", "secret", "user:pass", "https://").none { it in frozen })
        check(freezeErikaFailure(phases, "source", 7, ErikaStage.PLAYBACK, failure, "", emptySet(), 0,
            ErikaOpenProbe(), 200, "{}") == null)
        val cycleA = IllegalStateException("title")
        val cycleB = IllegalStateException("secret", cycleA)
        cycleA.initCause(cycleB)
        check(capture(cycleA).causesTruncated)
        var chain: Throwable = VerifyError("end")
        repeat(8) { chain = IllegalStateException("title", chain) }
        val bounded = capture(chain)
        check(bounded.causes.size == 3 && bounded.causesTruncated)
    }
}
