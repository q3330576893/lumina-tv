package com.lumina.tv

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.diag.PlaybackFailureStore
import com.lumina.tv.player.*
import com.lumina.tv.ui.screens.PlaybackFailureObservation
import com.lumina.tv.ui.screens.PlaybackObservationClock
import com.lumina.tv.ui.screens.StartupBandwidthMonitor
import com.lumina.tv.ui.screens.bufferingTimeoutAttribution
import com.lumina.tv.ui.screens.observedPlaybackFailure
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Date
import java.util.zip.ZipFile

/** JVM checks call the same recovery, analytics, evidence writer and archive code as playback. */
object M13Checks {
    @JvmStatic fun main(args: Array<String>) {
        M13WatchdogChecks.run()
        bufferingFirstFrame()
        recoveryBudget()
        timeoutAttribution()
        bandwidthObservation()
        renderStallEvidence()
        playerErrorEvidence()
        emptyFailureGap()
        analyticsNullTimeline()
        exportAndListenerWiring()
        println("M13 PASS: BUFFERING first frame, 8s shared budget, attribution, failure files, safe analytics, Downloads export")
    }

    private fun bufferingFirstFrame() {
        fun tick(machine: FirstFrameRecovery, budget: PlaybackRecoveryBudget, now: Long,
                 surface: Boolean = true, ahead: Long = 600_000) = machine.tick(now, 1,
            ready = false, selectedVideo = true, surfaceValid = surface, playing = true, budget = budget,
            bufferingWithData = ahead >= 30_000)
        val budget = PlaybackRecoveryBudget()
        val absent = FirstFrameRecovery().apply { beginLoad(1, 0) }
        check(tick(absent, budget, 0, surface = false) == null && absent.ownsRecovery)
        check(absent.stage == FirstFrameStage.WaitingSurface)
        check(tick(absent, budget, 14_999, surface = false) == null)
        check(tick(absent, budget, 15_000, surface = false) == FirstFrameAction.TERMINAL)
        check(budget.attempts == 0)
        val buffered = FirstFrameRecovery().apply { beginLoad(1, 0) }
        check(tick(buffered, budget, 0) == null)
        check(tick(buffered, budget, 7_999) == null)
        check(tick(buffered, budget, 8_000) == FirstFrameAction.REBIND && budget.attempts == 0)
        val little = FirstFrameRecovery().apply { beginLoad(1, 0) }
        check(tick(little, budget, 0, ahead = 5_000) == null)
        check(tick(little, budget, 100_000, ahead = 5_000) == null && !little.ownsRecovery)
        val exhausted = PlaybackRecoveryBudget()
        listOf(0L, 8_000L, 16_000L).forEach { check(exhausted.tryAcquire(it)) }
        val limited = FirstFrameRecovery().apply { beginLoad(1, 20_000) }
        check(tick(limited, exhausted, 20_000) == null)
        check(tick(limited, exhausted, 28_000) == FirstFrameAction.REBIND)
        check(tick(limited, exhausted, 30_000) == FirstFrameAction.TERMINAL)
        check(tick(limited, exhausted, 300_000) == null && exhausted.attempts == 3)
        val screen = screen()
        val rebind = screen.substringAfter("FirstFrameAction.REBIND ->").substringBefore("FirstFrameAction.RECREATE,")
        check("clearVideoSurface()" in rebind && "setVideoSurface(surface)" in rebind)
        check("requestPlaybackReload" !in rebind && "loadSource" !in rebind && "resolvePlayback" !in rebind)
        check("(firstFrameRecovery.ownsRecovery || bufferingWithData)" in screen)
        println("M13.bufferingFirstFrame PASS: 600s buffered -> REBIND at 8s; absent Surface -> TERMINAL at 15s; 5s excluded; budget bounded")
    }

    private fun recoveryBudget() {
        val budget = PlaybackRecoveryBudget()
        check(budget.cooldownRemainingMs(0) == 0L)
        check(budget.tryAcquire(0, PlaybackRecoveryKind.FIRST_FRAME_RECREATE))
        check(budget.cooldownRemainingMs(0) == 8_000L)
        check(budget.cooldownRemainingMs(7_999) == 1L && !budget.tryAcquire(7_999))
        check(budget.tryAcquire(8_000) && budget.tryAcquire(16_000))
        check(budget.exhausted && !budget.tryAcquire(100_000))
        budget.resetForNewItem()
        check(budget.attempts == 0 && budget.cooldownRemainingMs(0) == 0L)
        check(PlaybackRecoveryKind.entries.all(budget::available))
        check(budget.tryAcquire(0, PlaybackRecoveryKind.FIRST_FRAME_RECREATE))
        val screen = screen()
        check(screen.split("resetForNewItem()").size == 2)
        check("val recoveryBudget = PlaybackRecoveryBudget().apply { resetForNewItem() }" in screen)
        check("if (waitMs > 0L) {\n            playbackStatusNotice = \"播放恢复需要稍候，将自动继续尝试\"" in screen)
        check("recoverAutomatically(\"watchdog:${'$'}{reason.name}\", generation,\n" in screen)
        println("M13.recoveryBudget PASS: first wait=0; next wait<=8000; same-item ceiling=3; new item clears all permits")
    }

    private fun timeoutAttribution() {
        val render = bufferingTimeoutAttribution(726_799)
        check(render == ("正在准备画面，请稍候" to "渲染"))
        check(listOf("服务端", "网络", "缓存").none { it in render.first })
        check(bufferingTimeoutAttribution(29_999).first.contains("服务端未返回"))
        check(bufferingTimeoutAttribution(null).second == "连接")
        println("M13.timeoutAttribution PASS: render=正在准备画面，请稍候; no-data=缓冲超时：服务端未返回数据")
    }

    private fun bandwidthObservation() {
        val monitor = StartupBandwidthMonitor()
        check(monitor.sample(1, 0, 2_000_000, 14_000_000, true) == null)
        check(monitor.sample(1, 5_999, 2_000_000, 14_000_000, true) == null)
        val notice = checkNotNull(monitor.sample(1, 6_000, 2_000_000, 14_000_000, true))
        check(notice == "当前网络 2.0 Mbps，片源需要 14 Mbps")
        check(bufferingTimeoutAttribution(5_000, notice) == (notice to "带宽"))
        check(bufferingTimeoutAttribution(600_000, notice) == ("正在准备画面，请稍候" to "渲染"))
        check(monitor.sample(1, 6_001, 20_000_000, 14_000_000, true) == null)
        check(monitor.sample(1, 12_001, 20_000_000, 14_000_000, true) == null)
        check(monitor.sample(1, 20_000, 0, 14_000_000, true) == null)
        check(monitor.sample(1, 26_000, 0, 14_000_000, true) == null)
        check(monitor.sample(1, 30_000, 2_000_000, 14_000_000, true) == null)
        check(monitor.sample(1, 35_999, 2_000_000, 14_000_000, true) == null)
        check(monitor.sample(2, 36_000, 2_000_000, 14_000_000, true) == null)
        check(monitor.sample(2, 42_000, 2_000_000, 14_000_000, true) == notice)
        check(monitor.sample(2, 42_001, 2_000_000, 14_000_000, false) == null)
        check(monitor.sample(2, 48_001, 2_000_000, 14_000_000, false) == null)
        println("M13.bandwidthObservation PASS: 2/14Mbps warns at 6s; 20Mbps/unknown excluded; generation reset; rendering attribution wins. Automatic downgrade BLOCKED by data-layer 20Mbps floor.")
    }

    private fun input(error: PlaybackException? = null) = PlaybackFailureInput(
        failure = error, playbackException = error, http = PlaybackHttpTrace { null }.snapshot(null),
        sessionId = "m13-fixture", generation = 2, loadIdentity = JSONObject().put("generation", 2),
        engine = "media3", decoderName = null, decoderMime = null, hardwareAccelerated = null, initResult = null,
        fallbackHistory = JSONArray(), audioProbe = JSONObject(), audioSelection = JSONObject(),
        phaseTimeline = JSONObject(), nativeVersions = JSONObject(), abi = JSONArray(), hdr = null,
        engineSelectionReason = "test fixture",
    )

    private fun observation(event: String = "watchdog", reason: String? = "RENDER_STALL") =
        PlaybackFailureObservation(event, "media3", 2, 1_000, 727_799, reason, 7_000, 4_000, 2.0, 14_000_000)

    private fun renderStallEvidence() = inDirectory { directory ->
        val record = observedPlaybackFailure(input(), observation())
        val file = PlaybackFailureStore.write(directory, record.toString())
        val written = JSONObject(file.readText())
        check(written.length() > 0 && written.getString("watchdogReason") == "RENDER_STALL")
        check(written.getLong("bufferedPositionMs") == 727_799L)
        check(written.getJSONObject("exception").isNull("class"))
        check(written.getJSONObject("decoder").isNull("name"))
        val gap = DiagExporter.failureGap(written).getJSONArray("missing").toString()
        check("decoder.name" in gap && "http.status" in gap && "bufferedPositionMs" !in gap)
        val zipFile = File(directory, "render-stall.zip")
        DiagExporter.writeArchive(zipFile, mapOf("playback-failure.json" to file.readText())) { _, _ -> }
        ZipFile(zipFile).use { zip ->
            val packaged = JSONObject(zip.getInputStream(zip.getEntry("playback-failure.json")).bufferedReader().readText())
            check(packaged.getString("watchdogReason") == "RENDER_STALL")
            check(packaged.getLong("bufferedPositionMs") == 727_799L)
        }
        val clock = PlaybackObservationClock()
        check(clock.sample(1, 0, 2, 0) == (0L to 0L))
        check(clock.sample(1, 7_000, 2, 0) == (7_000L to 7_000L))
        check(clock.sample(2, 8_000, 2, 0) == (0L to 0L))
        check(clock.sample(2, 9_000, null, null) == (null to null))
        println("M13.renderStallEvidence PASS: playback-failure.json and ZIP nonempty; watchdogReason=RENDER_STALL bufferedPositionMs=727799; unknowns=null+gap")
    }

    private fun playerErrorEvidence() = inDirectory { directory ->
        val cause = IOException("fixture decoder failure", IllegalStateException("fixture cause"))
        val error = playbackErrorSample(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, cause)
        val file = PlaybackFailureStore.write(directory,
            observedPlaybackFailure(input(error), observation("Player.ERROR", null)).toString())
        val record = JSONObject(file.readText())
        check(record.getJSONObject("media3").getInt("errorCode") == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)
        val exception = record.getJSONObject("exception")
        check(exception.getString("class") == error.javaClass.name)
        check(exception.getString("message") == "sample" && exception.getJSONArray("stackFrames").length() > 0)
        check(exception.getJSONObject("cause").getString("class") == IOException::class.java.name)
        check(exception.getJSONObject("cause").getJSONObject("cause").getString("class") == IllegalStateException::class.java.name)
        println("M13.playerErrorEvidence PASS: media3.errorCode=4001; real exception class/message/cause/stackFrames persisted")
    }

    private fun emptyFailureGap() = inDirectory { directory ->
        val file = File(directory, "empty.zip")
        DiagExporter.writeArchive(file, mapOf("playback-failure.json" to "{}")) { _, _ -> }
        ZipFile(file).use { zip ->
            check(JSONObject(zip.getInputStream(zip.getEntry("playback-failure.json")).bufferedReader().readText()).length() == 0)
            val gap = JSONObject(zip.getInputStream(zip.getEntry("diagnostics-gap.json")).bufferedReader().readText())
            check(gap.getString("playbackFailure") == "empty")
            check(gap.getString("reason") == "no failure observed this session")
        }
        println("M13.emptyFailureGap PASS: no failure -> playbackFailure=empty; reason=no failure observed this session")
    }

    private fun <T> allocate(type: Class<T>): T {
        // Android's compile classpath excludes sun.misc, while the offline JVM provides it.
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        return type.cast(unsafeClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, type))
    }
    private fun set(instance: Any, name: String, value: Any?) {
        instance.javaClass.getField(name).apply { isAccessible = true }.set(instance, value)
    }

    private fun analyticsNullTimeline() {
        val logs = mutableListOf<String>()
        val analytics = PlaybackAnalytics(100, log = logs::add)
        // Deliberately bypass the constructor to reproduce an event with a null timeline.
        val event = allocate(AnalyticsListener.EventTime::class.java)
        val load = allocate(LoadEventInfo::class.java)
        set(load, "bytesLoaded", 250_000L); set(load, "loadDurationMs", 1_000L)
        val data = MediaLoadData(C.DATA_TYPE_MEDIA)
        fun callbacks() {
            analytics.onLoadCompleted(event, load, data)
            analytics.onLoadError(event, load, data, IOException("fixture"), false)
            analytics.onRenderedFirstFrame(event, Any(), 200)
            analytics.onDroppedVideoFrames(event, 3, 100)
            analytics.onAudioUnderrun(event, 1_024, 100, 200)
        }
        callbacks()
        check(analytics.bandwidthBps == 0L && logs.isEmpty())
        set(event, "timeline", object : Timeline() {
            override fun getWindowCount() = 1
            override fun getPeriodCount() = 1
            override fun getIndexOfPeriod(uid: Any) = 0
            override fun getUidOfPeriod(periodIndex: Int): Any = "fixture"
            override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window = window
            override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period = period
        })
        callbacks() // A window event with no mediaPeriodId remains valid.
        check(analytics.bandwidthBps == 2_000_000L && analytics.totalBytes == 250_000L)
        set(load, "bytesLoaded", 750_000L); set(load, "loadDurationMs", 1_000L)
        analytics.onLoadCompleted(event, load, data)
        check(analytics.bandwidthBps == 4_000_000L)
        analytics.observeBuffering(true, 1_000); analytics.observeBuffering(false, 2_000); analytics.summary()
        check(logs.last().contains("m3o stats startup=100 rebuffer=1/1000ms dropped=3 underrun=1 bw=4.0Mbps"))
        val throwing = PlaybackAnalytics(0, accepts = { throw IllegalStateException("fixture") }, log = logs::add)
        throwing.onLoadCompleted(event, load, data)
        check(logs.last().contains("callbackFailed=java.lang.IllegalStateException"))
        PlaybackAnalytics(0, log = { throw IOException("logger fixture") }).onLoadCompleted(event, load, data)
        println("M13.analyticsNullTimeline PASS: all 5 callbacks tolerate null timeline; null period allowed; byte-weighted bw=4Mbps; callback/log failures contained")
    }

    private fun exportAndListenerWiring() {
        val screen = screen()
        check("PlaybackStatsListener" !in screen)
        val detach = screen.substringAfter("fun PlayerController.detachPlaybackAnalytics(").substringBefore("internal fun PlayerController.createMedia3Player")
        check("removeAnalyticsListener(listener)" in detach)
        val reload = screen.substringAfter("fun PlayerController.requestPlaybackReload(").substringBefore("fun ", "")
        check(reload.indexOf("detachPlaybackAnalytics(media3Player)") in 0 until reload.indexOf("reloadPending = true"))
        val load = screen.substringAfter("fun PlayerController.loadSource(").substringBefore("fun PlayerController.buildDiagPayload")
        check(load.indexOf("detachPlaybackAnalytics(retiringPlayer)") in 0 until load.indexOf("createMedia3Player(resourcePlan"))
        check("exo.addAnalyticsListener(loadAnalytics)" in load)
        val exporter = File("src/main/java/com/lumina/tv/diag/DiagExporter.kt").readText()
        check("MediaStore.Downloads.EXTERNAL_CONTENT_URI" in exporter)
        check("Environment.DIRECTORY_DOWNLOADS + \"/LuminaTV/\"" in exporter)
        check(exporter.indexOf("IS_PENDING, 1") < exporter.indexOf("openOutputStream(uri"))
        check(exporter.indexOf("openOutputStream(uri") < exporter.indexOf("IS_PENDING, 0"))
        check("MediaStore.Downloads.DATA" in exporter && "return File(path)" in exporter)
        check("source.copyTo(destination" in exporter && "WRITE_EXTERNAL_STORAGE" in exporter)
        check("chmod" !in exporter.substringAfter("internal fun publishToDownloads").substringBefore("private fun readPrefix"))
        val dialog = File("src/main/java/com/lumina/tv/ui/components/DiagExportDialog.kt").readText()
        check("已保存到 \${resultPath.orEmpty()}" in dialog && "resultPath = file.absolutePath" in dialog)
        check("保存到其他位置…" in dialog && "ActivityResultContracts.RequestPermission()" in dialog)
        val playerExport = File("src/main/java/com/lumina/tv/ui/screens/PlayerDiagnostics.kt").readText()
        check("DiagExporter.publishToDownloads(context, out, files, mode)" in playerExport)
        val name = DiagExporter.archiveName("playback", Date(1_795_936_000_000))
        check(name.matches(Regex("lumina-diag-playback-\\d{8}-\\d{6}-\\d{3}\\.zip")))
        check("Download/LuminaTV/" in File("src/main/res/xml/diag_file_paths.xml").readText())
        println("M13.exportAndListenerWiring PASS: PlaybackStatsListener absent; remove before reload; MediaStore.Downloads primary + legacy permission + actual-path message + secondary SAF")
    }

    private fun screen() = com.lumina.tv.playerScreenSource().replace("\r\n", "\n")
    private fun inDirectory(action: (File) -> Unit) {
        val directory = Files.createTempDirectory("m13-check-").toFile()
        try { action(directory) } finally { directory.deleteRecursively() }
    }
}
