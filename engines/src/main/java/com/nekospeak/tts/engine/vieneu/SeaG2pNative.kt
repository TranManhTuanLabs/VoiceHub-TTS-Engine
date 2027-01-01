package com.nekospeak.tts.engine.vieneu

// Purpose: JNI bridge to the Rust sea-g2p C ABI (libsea_g2p_rs.so).
// The .so is cross-compiled for arm64-v8a from pnnbao97/sea-g2p (capi
// feature, pinned commit) and shipped in app jniLibs; until it lands,
// open() returns false and VieNeu reports the missing native library
// instead of phonemizing with the wrong alphabet.
internal object SeaG2pNative {
    // Purpose: load the JNI wrapper once, remembering failure detail.
    private val loadResult: Result<Unit> = runCatching {
        System.loadLibrary("vieneu_g2p")
    }
    private val loaded: Boolean = loadResult.isSuccess

    // Purpose: detail from the most recent failed open(), for lastError().
    private var openError: String? = null

    // Purpose: open the sea_g2p.bin dictionary; false when unavailable,
    // with the dlopen/dlsym/sea_g2p_open detail recorded in openError.
    fun open(dictPath: String): Boolean {
        if (!loaded) {
            openError = "libvieneu_g2p.so load failed: " + loadDetail()
            return false
        }
        val opened = runCatching { nativeOpen(dictPath) }.getOrElse { error ->
            openError = "nativeOpen threw: " + (error.message ?: error.toString())
            return false
        }
        // Purpose: nativeLastError stays callable after a failed open and
        // carries the dlerror / sea_g2p_last_error text from the wrapper.
        openError = if (opened) {
            null
        } else {
            runCatching { nativeLastError() }.getOrNull()
                ?: "nativeOpen returned false with no native detail"
        }
        return opened
    }

    // Purpose: phonemize with punctuation normalisation; null on failure.
    fun phonemize(text: String): String? =
        if (loaded) nativePhonemize(text) else null

    // Purpose: last native error message for diagnostics, including the
    // recorded open() failure even when the Rust library never loaded.
    fun lastError(): String =
        openError
            ?: if (loaded) {
                runCatching { nativeLastError() }.getOrNull()
                    ?: "unknown sea-g2p error"
            } else {
                "libvieneu_g2p.so load failed: " + loadDetail()
            }

    // Purpose: wrapper load failure text (UnsatisfiedLinkError detail).
    private fun loadDetail(): String {
        val error = loadResult.exceptionOrNull()
        return error?.message ?: error.toString()
    }

    // Purpose: release the dictionary handle.
    fun close() {
        if (loaded) nativeClose()
    }

    // Purpose: native entry points implemented in sea_g2p_jni.c.
    private external fun nativeOpen(dictPath: String): Boolean
    private external fun nativePhonemize(text: String): String?
    private external fun nativeLastError(): String?
    private external fun nativeClose()
}
