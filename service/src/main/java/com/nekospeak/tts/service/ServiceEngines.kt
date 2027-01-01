package com.nekospeak.tts.service

import com.nekospeak.tts.engine.TtsEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns the selected service engine plus a small warm cache of routed engines.
 *
 * Routed engines (for example VieNeu for Vietnamese segments alternating with Paradee for
 * English ones) stay initialized between requests and segments, so their ONNX sessions are
 * not reloaded for every short segment. At most [MAX_ROUTED_ENGINES] routed engines are
 * kept, keyed by model id; the least recently used one is evicted and released first.
 * One-shot explicit request engines are never installed here. Stopping synthesis only
 * cancels the in-flight generation (see FrameworkSynthesis.stop); it does not touch this
 * cache. Cached engines are released on eviction, on selected-engine reload, on memory
 * pressure via [dropRouted], and on [close] when the service is destroyed.
 */
internal class ServiceEngines(
    private val scope: CoroutineScope,
    private val onFailure: (Throwable) -> Unit,
) {
    private companion object {
        const val MAX_ROUTED_ENGINES = 3
    }

    private val synthesis = Mutex()
    private var generation = 0L
    private var closed = false
    @Volatile private var loading: Job? = null

    private data class Loaded(val model: String, val engine: TtsEngine)

    @Volatile private var loaded: Loaded? = null

    // Access-order map: iteration order is least- to most-recently used. Every access
    // happens under the synthesis mutex (useRouted, dropRouted, close, and the reload
    // publication below), so no extra synchronization is needed and an engine can never
    // be evicted or released while a synthesis lease is using it.
    private val routed = LinkedHashMap<String, TtsEngine>(MAX_ROUTED_ENGINES, 0.75f, true)

    val current: TtsEngine?
        get() = loaded?.engine

    fun forModel(model: String): TtsEngine? = loaded?.takeIf { it.model == model }?.engine

    /** Removes every warm routed engine; caller must hold the synthesis mutex. */
    private fun drainRouted(): List<TtsEngine> {
        val engines = routed.values.toList()
        routed.clear()
        return engines
    }

    private fun releaseAll(engines: Collection<TtsEngine>) {
        engines.forEach { runCatching(it::release).onFailure(onFailure) }
    }

    @Synchronized
    fun reload(model: String = "", create: () -> TtsEngine) {
        if (closed) return
        val ticket = ++generation
        loading?.cancel()
        loading =
            scope.launch(Dispatchers.IO) {
                var unpublished: TtsEngine? = null
                try {
                    val candidate = create()
                    unpublished = candidate
                    if (!candidate.initialize()) return@launch
                    synthesis.withLock {
                        var stale: List<TtsEngine> = emptyList()
                        synchronized(this@ServiceEngines) {
                            if (closed || generation != ticket) return@withLock
                            // A selected-engine reload also invalidates warm routed
                            // engines: they were built from the previous settings.
                            stale = drainRouted() + listOfNotNull(current)
                            loaded = Loaded(model, candidate)
                            unpublished = null
                        }
                        releaseAll(stale.distinct().filter { it !== candidate })
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Throwable) {
                    onFailure(failure)
                } finally {
                    // Initialization may fail or finish after a newer model was selected.
                    unpublished?.let { runCatching(it::release).onFailure(onFailure) }
                }
            }
    }

    suspend fun awaitLoading(timeoutMs: Long) {
        val job = loading ?: return
        withTimeoutOrNull(timeoutMs) { job.join() }
    }

    /** Take the snapshot under the same lock that protects replacement and release. */
    suspend fun <T> use(model: String = "", block: suspend (TtsEngine?) -> T): T =
        synthesis.withLock {
            block(forModel(model))
        }

    /**
     * The synthesis lease covers init, use, replacement and release; never mutate saved selection.
     *
     * A warm routed engine for [model] is reused as-is; only a cache miss creates and
     * initializes a new engine. A failed initialization leaves the existing warm engines
     * untouched. Inserting beyond [MAX_ROUTED_ENGINES] evicts and releases the least
     * recently used routed engine.
     */
    suspend fun <T> useRouted(
        model: String,
        create: () -> TtsEngine,
        block: suspend (TtsEngine?) -> T,
    ): T = synthesis.withLock {
        if (closed) return@withLock block(null)
        val primary = forModel(model)
        if (primary != null) return@withLock block(primary)
        val warm = routed[model]
        if (warm != null && warm.isInitialized()) return@withLock block(warm)
        if (warm != null) {
            // A cached engine that no longer reports initialized must not be reused.
            routed.remove(model)
            releaseAll(listOf(warm))
        }
        var candidate: TtsEngine? = null
        try {
            val created = create()
            candidate = created
            if (created.initialize()) {
                routed[model] = created
                while (routed.size > MAX_ROUTED_ENGINES) {
                    val eldest = routed.entries.first()
                    routed.remove(eldest.key)
                    releaseAll(listOf(eldest.value))
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            onFailure(failure)
        } finally {
            if (routed[model] !== candidate) candidate?.release()
        }
        block(routed[model])
    }

    /** Releases every warm routed engine, e.g. under critical memory pressure. */
    suspend fun dropRouted() = synthesis.withLock {
        releaseAll(drainRouted())
    }

    suspend fun close() {
        synchronized(this) {
            closed = true
            loading?.cancel()
        }
        synthesis.withLock {
            val stale = drainRouted() + listOfNotNull(current)
            loaded = null
            releaseAll(stale.distinct())
        }
    }
}
