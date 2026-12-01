package com.lumina.tv.player

/** The binding's property setter returns void; read it back before starting a network load. */
internal fun applyMpvUserAgent(
    value: String,
    setProperty: (String, String) -> Unit,
    setOption: (String, String) -> Int,
    getProperty: (String) -> String?,
): Boolean {
    if (runCatching { setProperty("user-agent", value); getProperty("user-agent") == value }.getOrDefault(false)) {
        return true
    }
    // The option API corresponds to --user-agent and exposes libmpv's acceptance code.
    return runCatching {
        setOption("user-agent", value) >= 0 && getProperty("user-agent") == value
    }.getOrDefault(false)
}
