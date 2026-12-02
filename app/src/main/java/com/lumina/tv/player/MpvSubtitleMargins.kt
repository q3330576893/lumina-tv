package com.lumina.tv.player

/** Optional native options: preserve sub-pos, restore partial writes, and log once per controller. */
internal class MpvSubtitleMargins {
    private var unsupportedLogged = false

    fun apply(
        margins: Map<String, String>,
        getProperty: (String) -> String?,
        setOption: (String, String) -> Int,
        onUnsupported: () -> Unit,
    ): Boolean {
        val previous = linkedMapOf<String, String>()
        val attempted = mutableListOf<String>()
        val applied = runCatching {
            // Snapshot before writing so an unavailable property leaves native defaults untouched.
            for (name in margins.keys + "sub-pos") {
                previous[name] = checkNotNull(getProperty(name))
            }
            for ((name, value) in margins + ("sub-pos" to previous.getValue("sub-pos"))) {
                attempted += name
                // Unlike the binding's void property setter, this API exposes native rejection codes.
                check(setOption(name, value) >= 0)
            }
        }.isSuccess
        if (applied) return true

        for (name in attempted.asReversed()) {
            runCatching { setOption(name, previous.getValue(name)) }
        }
        if (!unsupportedLogged) {
            unsupportedLogged = true
            runCatching { onUnsupported() }
        }
        return false
    }
}
