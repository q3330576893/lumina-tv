package com.lumina.tv.player.erika

/** Optional observation only. Regex compilation happens inside MainThreadLongTasks' failure boundary. */
internal class LooperDispatchNames {
    private val handlerName by lazy { Regex("""Handler\s*\(([A-Za-z_$][\w.$]*)\)""") }
    private val callbackName by lazy { Regex("""\}\s+([A-Za-z_$][\w.$]*)(?:@[\da-fA-F]+)?(?=:\s*-?\d+$)""") }

    fun extract(dispatch: String): String {
        val callback = callbackName.find(dispatch)?.groupValues?.get(1)?.takeUnless { it == "null" }
        val handler = handlerName.find(dispatch)?.groupValues?.get(1)
        return (callback ?: handler ?: "Handler").take(96)
    }
}
