package com.lumina.tv.ui.theme.glass

internal enum class GlassLevel(val key: String, val label: String) {
    Off("off", "关闭"), Basic("basic", "基础"), Standard("standard", "标准"), Extreme("extreme", "极致");

    fun lower(): GlassLevel = entries[(ordinal - 1).coerceAtLeast(0)]
}

/** Each implementation can be rolled back independently without changing preferences. */
internal data class GlassRollout(
    val extreme: Boolean = true,
    val standard: Boolean = true,
    val basic: Boolean = true,
) {
    fun available(level: GlassLevel): GlassLevel = when {
        level == GlassLevel.Extreme && !extreme -> available(GlassLevel.Standard)
        level == GlassLevel.Standard && !standard -> available(GlassLevel.Basic)
        level == GlassLevel.Basic && !basic -> GlassLevel.Off
        else -> level
    }
}

internal fun glassLowMemory(isLowRamDevice: Boolean, memoryClass: Int): Boolean =
    isLowRamDevice || memoryClass < 192

internal fun automaticGlassLevel(sdk: Int, lowMemory: Boolean, trueBlurEnabled: Boolean): GlassLevel = when {
    !trueBlurEnabled -> GlassLevel.Off
    sdk >= 33 && !lowMemory -> GlassLevel.Extreme
    sdk >= 31 -> GlassLevel.Standard
    else -> GlassLevel.Basic
}

/** Pure policy shared by the UI, frame monitor and JVM checks. Ceiling lasts for the process. */
internal class GlassPolicy(private val rollout: GlassRollout = GlassRollout()) {
    var sessionCeiling = GlassLevel.Extreme
        private set
    private val slowFrames = BooleanArray(60)
    private var index = 0
    private var samples = 0
    private var slowCount = 0
    private var sampledLevel: GlassLevel? = null

    fun resolve(sdk: Int, lowMemory: Boolean, trueBlurEnabled: Boolean, preference: String,
                playbackVisible: Boolean): GlassLevel {
        val capability = automaticGlassLevel(sdk, lowMemory, trueBlurEnabled)
        val requested = GlassLevel.entries.firstOrNull { it.key == preference } ?: capability
        val playbackCap = if (playbackVisible) GlassLevel.Standard else GlassLevel.Extreme
        return rollout.available(minOf(requested, capability, playbackCap, sessionCeiling))
    }

    fun resetFrames() {
        slowFrames.fill(false)
        index = 0
        samples = 0
        slowCount = 0
        sampledLevel = null
    }

    fun limitTo(level: GlassLevel) {
        sessionCeiling = minOf(sessionCeiling, rollout.available(level))
        resetFrames()
    }

    /** Rolling 60 rendered frames, not vsync gaps (an idle UI is not a slow frame). */
    fun frame(durationNanos: Long, level: GlassLevel): GlassLevel? {
        if (sampledLevel != level) {
            resetFrames()
            sampledLevel = level
        }
        if (level == GlassLevel.Off || durationNanos < 0L) return null
        if (slowFrames[index]) slowCount--
        slowFrames[index] = durationNanos > 32_000_000L
        if (slowFrames[index]) slowCount++
        index = (index + 1) % slowFrames.size
        samples = (samples + 1).coerceAtMost(slowFrames.size)
        if (samples < 60 || slowCount < 10) return null
        limitTo(level.lower())
        return sessionCeiling
    }
}

/** The renderer supplies the branch it took. Pre-31 Standard still uses Haze's scrim. */
private data class GlassRendering(val requested: GlassLevel, val actual: GlassLevel, val sdk: Int) {
    val fallback: String get() = when {
        requested == GlassLevel.Extreme && actual == GlassLevel.Standard -> if (sdk < 33) "sdk" else "shader"
        else -> "none"
    }
}

/** The three-layer budget is advisory. Track every mounted effect, including fallbacks. */
internal class GlassDiagnostics(private val sdk: Int) {
    companion object { const val MAX_LAYERS = 3 }
    private val policy = GlassPolicy()
    private val layers = linkedMapOf<Any, GlassRendering>()
    val mountedCount: Int get() = layers.size
    private var highestActual = GlassLevel.Off

    fun acquire(owner: Any, requested: GlassLevel, actual: GlassLevel) {
        val rendering = GlassRendering(requested, actual, sdk)
        layers[owner] = rendering
        highestActual = layers.values.maxOf { it.actual }
        if (rendering.fallback == "shader") policy.limitTo(GlassLevel.Standard)
    }

    fun release(owner: Any) {
        layers.remove(owner)
        highestActual = layers.values.maxOfOrNull { it.actual } ?: GlassLevel.Off
        resetFrames()
    }

    fun permits(owner: Any): Boolean = layers.keys.take(MAX_LAYERS).contains(owner)

    fun resetFrames() = policy.resetFrames()

    fun frame(durationNanos: Long, droppedReports: Int): Boolean {
        if (layers.isEmpty()) return false
        if (droppedReports > 0) resetFrames()
        val previous = policy.sessionCeiling
        val ceiling = policy.frame(durationNanos, highestActual) ?: return false
        return ceiling < previous
    }

    fun report(lowMemory: Boolean, trueBlurEnabled: Boolean, preference: String, playback: Boolean): String {
        val suggested = policy.resolve(sdk, lowMemory, trueBlurEnabled, preference, playback)
        val requested = layers.values.map { it.requested.key }.distinct().joinToString(",").ifEmpty { "off" }
        val actual = layers.values.map { it.actual.key }.distinct().joinToString(",").ifEmpty { "off" }
        val fallback = layers.values.map { it.fallback }.distinct().joinToString(",").ifEmpty { "none" }
        return "sdk=$sdk playback=$playback requested=$requested actual=$actual fallback=$fallback suggested=${suggested.key} " +
            "mountedLayers=$mountedCount suggestedMaxLayers=$MAX_LAYERS"
    }
}
