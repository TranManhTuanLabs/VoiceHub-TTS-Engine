package com.nekospeak.tts.engine.vieneu

// Purpose: JNI bridge to the Rust sea-g2p C ABI (libsea_g2p_rs.so).
// The .so is cross-compiled for arm64-v8a from pnnbao97/sea-g2p (capi
// feature, pinned commit) and shipped in app jniLibs; until it lands,
// open() returns false and VieNeu reports the missing native library
// instead of phonemizing with the wrong alphabet.
internal object SeaG2pNative {
    // Purpose: load the JNI wrapper once, remembering failure.
    private val loaded: Boolean = runCatching {
        System.loadLibrary("vieneu_g2p")
    }.isSuccess

    // Purpose: open the sea_g2p.bin dictionary; false when unavailable.
    fun open(dictPath: String): Boolean = loaded && nativeOpen(dictPath)

    // Purpose: phonemize with punctuation normalisation; null on failure.
    fun phonemize(text: String): String? =
        if (loaded) nativePhonemize(text) else null

    // Purpose: last native error message for diagnostics.
    fun lastError(): String =
        if (loaded) nativeLastError() ?: "unknown sea-g2p error"
        else "libvieneu_g2p.so not packaged for this ABI"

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
