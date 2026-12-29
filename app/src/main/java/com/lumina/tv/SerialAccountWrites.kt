package com.lumina.tv

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class SerialAccountWrites(
    private val main: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()

    suspend fun <T : Any> run(
        accept: () -> Boolean,
        persist: () -> T,
        publish: (T) -> Unit,
    ): T? = withContext(main) {
        mutex.withLock {
            currentCoroutineContext().ensureActive()
            if (!accept()) return@withLock null
            // Once accepted, keep ownership through both durable work and its publication.
            withContext(NonCancellable) {
                withContext(io) { persist() }.also(publish)
            }
        }
    }
}
