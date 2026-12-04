package com.lumina.tv

import com.lumina.tv.data.ProgressQueue
import com.lumina.tv.data.ProgressStorage
import com.lumina.tv.data.SerialProgressIo
import com.lumina.tv.diag.PageLog
import com.lumina.tv.player.FirstFrameAction
import com.lumina.tv.player.FirstFrameRecovery
import com.lumina.tv.player.FirstFrameStage
import com.lumina.tv.player.MpvAudioDiagnostics
import com.lumina.tv.player.MpvPlayerController
import com.lumina.tv.player.PlaybackRecoveryBudget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

object M32Checks {
    fun run() {
        firstFrameNullDeadlines()
        firstFrameLogOnce()
        parentlessDiagnostic()
        progressQueueIo()
        sourceGuards()
        println("M32Checks PASS: null deadlines; one inconsistency log; parentless diagnostic skipped; retry on IO; source guards")
    }

    private fun firstFrameNullDeadlines() {
        for (field in listOf("eligibleAt", "surfaceAt")) {
            val machine = FirstFrameRecovery().apply { beginLoad(1, 0) }
            val budget = PlaybackRecoveryBudget()
            val surfaceValid = field == "surfaceAt"
            fun tick(now: Long) = machine.tick(now, 1, true, true, surfaceValid, true, budget)
            check(tick(0) == null)
            machine.javaClass.getDeclaredField(field).apply { isAccessible = true }.set(machine, null)
            check(tick(100) == null) { "$field=null must skip this poll without an action" }
            check(machine.stage == FirstFrameStage.WaitingSurface && budget.attempts == 0)
            // Entry-time nulls are initialized normally: neither original deadline is shortened.
            val grace = if (surfaceValid) FirstFrameRecovery.FRAME_GRACE_MS else FirstFrameRecovery.SURFACE_LIMIT_MS
            check(tick(100 + grace - 1) == null)
            check(tick(100 + grace) == if (surfaceValid) FirstFrameAction.REBIND else FirstFrameAction.TERMINAL)
        }
        println("M32 firstFrame PASS: eligibleAt=null and surfaceAt=null tick returns null; normal grace/deadlines retained")
    }

    private fun firstFrameLogOnce() {
        val machine = FirstFrameRecovery().apply { beginLoad(1, 0) }
        // tick initializes null deadlines before reading them on the main thread. Exercise its
        // defensive handler directly, without a racy background writer or a production test hook.
        val fallback = machine.javaClass.getDeclaredMethod("inconsistentState").apply { isAccessible = true }
        val message = "firstFrame state inconsistent: eligibleAt/surfaceAt null"
        val before = PageLog.tail().lineSequence().count { it.endsWith("\t$message") }
        val observation = machine.observation
        check(fallback.invoke(machine) == null)
        val logged = PageLog.tail()
        check(logged.lineSequence().count { it.endsWith("\t$message") } == before + 1)
        repeat(50) { check(fallback.invoke(machine) == null) }
        check(PageLog.tail() == logged)
        check(machine.observation == observation && machine.stage == FirstFrameStage.WaitingSurface && !machine.ownsRecovery)
        machine.beginLoad(2, 100)
        check(fallback.invoke(machine) == null && PageLog.tail() == logged)
        println("M32 firstFrame log PASS: handler returns null; no stage change; one log across 52 calls and replacement load")
    }

    private fun parentlessDiagnostic() {
        // Allocate only the JVM object: append does not need Android services or a native player.
        val type = MpvAudioDiagnostics::class.java
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val diagnostics = type.cast(unsafeClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, type))
        val identity = MpvPlayerController.LoadIdentity(1, 1, false)
        val sessionIds = type.getDeclaredField("sessionIds").apply { isAccessible = true }.get(null) as AtomicLong
        type.getDeclaredField("active").apply { isAccessible = true }.set(diagnostics, identity)
        type.getDeclaredField("session").apply { isAccessible = true }.setLong(diagnostics, sessionIds.get())
        val initialized = type.getDeclaredField("initializedSession").apply { isAccessible = true }
        val previousSession = initialized.getLong(null)
        val append = type.getDeclaredMethod("append", File::class.java, String::class.java,
            Int::class.javaPrimitiveType, MpvPlayerController.LoadIdentity::class.java).apply { isAccessible = true }
        val directory = Files.createTempDirectory("m32-diagnostic-").toFile()
        try {
            initialized.setLong(null, -1L)
            for (parentless in listOf(File("m32-parentless.jsonl"), File.listRoots().first())) {
                check(parentless.parentFile == null)
                append.invoke(diagnostics, parentless, "skipped", 4096, identity)
                check(initialized.getLong(null) == -1L) { "A skipped diagnostic must not prepare a session" }
                check(PageLog.tail().lineSequence().last().endsWith("mpv diag skipped: no parent dir for ${parentless.name}"))
            }
            val file = File(directory, "mpv-audio.jsonl").apply { writeText("old") }
            val system = File(directory, "mpv-audio-system.log").apply { writeText("old") }
            append.invoke(diagnostics, file, "first", 4096, identity)
            check(file.readText() == "first\n" && system.readText().isEmpty())
            append.invoke(diagnostics, file, "second", 4096, identity)
            check(file.readText() == "first\nsecond\n")
            append.invoke(diagnostics, file, "stale", 4096, identity.copy())
            check(file.readText() == "first\nsecond\n")
        } finally {
            initialized.setLong(null, previousSession)
            check(directory.deleteRecursively())
        }
        println("M32 mpv diag PASS: relative/root parent=null skipped and logged; valid append/session reset and stale-load guard retained")
    }

    private fun progressQueueIo() = runBlocking {
        val caller = Thread.currentThread()
        // Even a caller supplying a non-IO scope must use SerialProgressIo's explicit IO worker.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val io = SerialProgressIo(scope)
        val reads = CopyOnWriteArrayList<Thread>()
        val storage = object : ProgressStorage {
            override fun read(): String {
                reads += Thread.currentThread()
                if (reads.size < 3) throw IOException("M32 injected read failure")
                return "[]"
            }
            override fun write(json: String) = Unit
        }
        try {
            val queue = ProgressQueue(storage = storage, io = io)
            withTimeout(5_000L) { queue.awaitLoaded() }
            check(reads.size == 3 && reads.all { it !== caller })
            queue.close()
            check(queue.flushAndAwait())
        } finally {
            try { withTimeout(5_000L) { io.closeAndAwait() } } finally { scope.cancel() }
        }
        println("M32 ProgressQueue PASS: all 3 read attempts on background worker; caller=${caller.name}; workers=${reads.map { it.name }.distinct()}")
    }

    private fun sourceGuards() {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        fun source(path: String) = root.resolve("src/main/java/com/lumina/tv/$path").readText().replace("\r\n", "\n")
        val firstFrame = source("player/FirstFrameRecovery.kt")
        check("eligibleAt!!" !in firstFrame && "surfaceAt!!" !in firstFrame)
        check("val eligible = eligibleAt ?: return inconsistentState()" in firstFrame)
        check("val surface = surfaceAt ?: return inconsistentState()" in firstFrame)
        val audio = source("player/MpvAudioDiagnostics.kt")
        check("parentFile!!" !in audio && "val parent = file.parentFile ?: run {" in audio)
        val detail = source("ui/screens/DetailScreen.kt")
        check("it0!!" !in detail && "else if (it0 == null)" in detail)
        val queue = source("data/ProgressQueue.kt")
        val init = queue.substringAfter("    init {").substringBefore("    internal suspend fun awaitLoaded")
        check("else io.submit {" in init && "load()" in init)
        check("Thread.sleep(LOAD_RETRY_DELAY_MS * (attempt - 1))" in queue)
        check("Blocking is safe here:" in queue && "Dispatchers.IO worker" in queue)
        val worker = source("data/ProgressPersistence.kt")
        check("scope.launch(Dispatchers.IO)" in worker && "for (command in commands) command()" in worker)
        println("M32 source PASS: targeted assertions absent; both null fallbacks wired; load -> FIFO worker -> Dispatchers.IO; sleep retained")
    }
}
