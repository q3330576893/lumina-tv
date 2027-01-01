package com.lumina.tv

import androidx.compose.ui.focus.FocusDirection
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.components.attemptFocusRecovery
import com.lumina.tv.ui.screens.LatestItemsLoader
import com.lumina.tv.ui.screens.settings.SettingsCategory
import com.lumina.tv.ui.screens.settings.SettingsRestore
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicReference

/** Contracts intentionally observe results, without matching production source spelling. */
object CrossLayerBehaviorChecks {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        val selected = args.toSet()
        if (selected.isEmpty() || "latest" in selected) latest()
        if (selected.isEmpty() || "generation" in selected) generation()
        if (selected.isEmpty() || "focus" in selected) focus()
    }

    private suspend fun latest() {
        val body = AtomicReference("""[{"Id":"kept","Name":"Kept","Type":"Movie"}]""")
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response = newFixedLengthResponse(body.get())
        }
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
        val client = EmbyClient("http://127.0.0.1:${server.listeningPort}", userId = "user")
        try {
            val loader = LatestItemsLoader()
            suspend fun load() = loader.load { client.getLatestResult("library", 3).getOrThrow() }
            load()
            check(loader.state.items.single().id == "kept" && loader.state.error == null)
            body.set("{}") // All endpoint/fallback responses fail parsing.
            load()
            check(loader.state.error != null && !loader.state.loading && loader.state.items.single().id == "kept") {
                "Latest request failure must reach UI and retain previous data"
            }
            body.set("[]")
            load()
            check(loader.state.error == null && !loader.state.loading && loader.state.items.isEmpty())
        } finally { client.close(); server.stop() }
    }

    private suspend fun generation() = coroutineScope {
        for (fails in listOf(false, true)) {
            val loader = LatestItemsLoader()
            val old = CompletableDeferred<Unit>()
            val pending = launch(start = CoroutineStart.UNDISPATCHED) {
                loader.load {
                    old.await()
                    if (fails) error("obsolete request")
                    listOf(MediaItem("old", "Old", "Movie"))
                }
            }
            loader.load { listOf(MediaItem("new", "New", "Movie")) }
            old.complete(Unit)
            pending.join()
            check(loader.state.items.single().id == "new" && loader.state.error == null && !loader.state.loading) {
                "Obsolete request published over the current generation"
            }
        }
    }

    private fun focus() {
        val restore = SettingsRestore()
        restore.servers = listOf("http://other", "http://kept")
        val selected = checkNotNull(restore.index(SettingsCategory.Account, "account:edit:http://kept", 7))
        var focused = "dialog"
        val calls = mutableListOf<String>()
        check(attemptFocusRecovery(FocusDirection.Left, listOf("removed", "row:$selected", "rail"), {
            calls += it
            if (it == "removed") throw IllegalStateException("detached")
            focused = it
            true
        }))
        check(focused == "row:$selected" && calls == listOf("removed", "row:$selected")) {
            "Closing a dialog lost its restored row focus"
        }
        check(!attemptFocusRecovery(FocusDirection.Left, listOf("removed"), { false }))
        check(focused == "row:$selected")
    }
}
