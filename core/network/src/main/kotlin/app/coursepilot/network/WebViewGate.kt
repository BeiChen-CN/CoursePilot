package app.coursepilot.network

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Global gate for every WebView operation. Two accounts must never share the
 * process-wide CookieManager at the same time.
 */
object WebViewGate {
    private val mutex = Mutex()
    private val inUse = java.util.concurrent.atomic.AtomicBoolean(false)

    suspend fun <T> withSession(block: suspend () -> T): T = mutex.withLock { block() }

    /** Whole-screen ownership; returns false if another login page is open. */
    fun acquire(): Boolean = inUse.compareAndSet(false, true)

    fun release() {
        inUse.set(false)
    }
}
