// Purpose: JNI bridge from SeaG2pNative to the sea-g2p Rust C ABI.
#define _GNU_SOURCE 1
#include <jni.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

// Purpose: sea-g2p C ABI function shapes, resolved at runtime.
typedef void *(*SeaOpenFn)(const char *);
typedef char *(*SeaPhonemizeFn)(const void *, const char *, int);
typedef void (*SeaFreeFn)(char *);
typedef void (*SeaCloseFn)(void *);
typedef const char *(*SeaErrorFn)(void);

// Purpose: single shared dictionary handle for the whole process.
static void *g_library = NULL;
static void *g_handle = NULL;
static SeaOpenFn g_open = NULL;
static SeaPhonemizeFn g_phonemize = NULL;
static SeaFreeFn g_free = NULL;
static SeaCloseFn g_close = NULL;
static SeaErrorFn g_error = NULL;

// Purpose: last dlopen/dlsym/sea_g2p_open failure, kept even when the
// Rust library never loaded so nativeLastError can still report it.
static char g_last_error[1024] = "";

// Purpose: record a failure detail (dlerror or sea_g2p_last_error text).
static void set_last_error(const char *stage, const char *detail) {
    snprintf(g_last_error, sizeof(g_last_error), "%s: %s", stage,
             (detail && detail[0]) ? detail : "no detail reported");
}

// Purpose: dlopen libsea_g2p_rs.so by bare name, then by absolute path
// beside this wrapper (dladdr), capturing dlerror from both attempts.
// The sibling path also covers the base.apk!/lib/<abi>/ layout, which
// Android linker accepts, when the bare name is not searchable.
static void *open_sea_library(void) {
    (void) dlerror();
    void *library = dlopen("libsea_g2p_rs.so", RTLD_NOW | RTLD_LOCAL);
    if (library) return library;
    const char *bare_error = dlerror();
    char bare_detail[512];
    snprintf(bare_detail, sizeof(bare_detail), "%s",
             bare_error ? bare_error : "dlopen returned NULL");
    Dl_info info;
    if (dladdr((void *) open_sea_library, &info) && info.dli_fname) {
        const char *slash = strrchr(info.dli_fname, '/');
        if (slash) {
            char sibling[1024];
            snprintf(sibling, sizeof(sibling), "%.*s/libsea_g2p_rs.so",
                     (int) (slash - info.dli_fname), info.dli_fname);
            (void) dlerror();
            library = dlopen(sibling, RTLD_NOW | RTLD_LOCAL);
            if (library) return library;
            const char *sibling_error = dlerror();
            snprintf(g_last_error, sizeof(g_last_error),
                     "dlopen(libsea_g2p_rs.so) failed: %s; "
                     "dlopen(%s) failed: %s",
                     bare_detail, sibling,
                     sibling_error ? sibling_error : "dlopen returned NULL");
            return NULL;
        }
    }
    set_last_error("dlopen(libsea_g2p_rs.so) failed", bare_detail);
    return NULL;
}

// Purpose: resolve one symbol, recording dlerror when it is missing.
static void *resolve_symbol(const char *name) {
    (void) dlerror();
    void *symbol = dlsym(g_library, name);
    if (!symbol) {
        char stage[128];
        snprintf(stage, sizeof(stage), "dlsym(%s) failed", name);
        set_last_error(stage, dlerror());
    }
    return symbol;
}

// Purpose: load libsea_g2p_rs.so and open the dictionary once.
JNIEXPORT jboolean JNICALL
Java_com_nekospeak_tts_engine_vieneu_SeaG2pNative_nativeOpen(
        JNIEnv *env, jobject thiz, jstring dict_path) {
    (void) thiz;
    if (g_handle) return JNI_TRUE;
    g_last_error[0] = 0;
    if (!g_library) {
        // Purpose: the Rust library ships beside this wrapper in jniLibs.
        g_library = open_sea_library();
        if (!g_library) return JNI_FALSE;
        g_open = (SeaOpenFn) resolve_symbol("sea_g2p_open");
        g_phonemize = (SeaPhonemizeFn) resolve_symbol("sea_g2p_phonemize");
        g_free = (SeaFreeFn) resolve_symbol("sea_g2p_string_free");
        g_close = (SeaCloseFn) resolve_symbol("sea_g2p_close");
        g_error = (SeaErrorFn) resolve_symbol("sea_g2p_last_error");
        if (!g_open || !g_phonemize || !g_free) {
            if (!g_last_error[0]) {
                set_last_error("sea-g2p symbols missing", NULL);
            }
            return JNI_FALSE;
        }
        g_last_error[0] = 0;
    }
    if (!g_open) {
        set_last_error("sea_g2p_open unavailable", NULL);
        return JNI_FALSE;
    }
    const char *path = (*env)->GetStringUTFChars(env, dict_path, NULL);
    if (!path) {
        set_last_error("sea_g2p_open dictionary path unreadable", NULL);
        return JNI_FALSE;
    }
    g_handle = g_open(path);
    if (!g_handle) {
        const char *detail = g_error ? g_error() : NULL;
        if (detail && detail[0]) {
            char stage[512];
            snprintf(stage, sizeof(stage), "sea_g2p_open(%s) failed", path);
            set_last_error(stage, detail);
        } else {
            char message[768];
            snprintf(message, sizeof(message),
                     "sea_g2p_open(%s) returned NULL "
                     "(sea_g2p_last_error empty)", path);
            set_last_error(message, NULL);
        }
    }
    (*env)->ReleaseStringUTFChars(env, dict_path, path);
    return g_handle ? JNI_TRUE : JNI_FALSE;
}

// Purpose: phonemize one text chunk with punctuation normalisation.
JNIEXPORT jstring JNICALL
Java_com_nekospeak_tts_engine_vieneu_SeaG2pNative_nativePhonemize(
        JNIEnv *env, jobject thiz, jstring text) {
    (void) thiz;
    if (!g_handle || !g_phonemize) return NULL;
    const char *input = (*env)->GetStringUTFChars(env, text, NULL);
    if (!input) return NULL;
    char *result = g_phonemize(g_handle, input, 1);
    (*env)->ReleaseStringUTFChars(env, text, input);
    if (!result) return NULL;
    jstring output = (*env)->NewStringUTF(env, result);
    g_free(result);
    return output;
}

// Purpose: surface the recorded dlopen/dlsym/open failure, or the
// Rust-side error, to Kotlin. Callable even when open() failed.
JNIEXPORT jstring JNICALL
Java_com_nekospeak_tts_engine_vieneu_SeaG2pNative_nativeLastError(
        JNIEnv *env, jobject thiz) {
    (void) thiz;
    if (g_last_error[0]) return (*env)->NewStringUTF(env, g_last_error);
    const char *message = g_error ? g_error() : NULL;
    return (*env)->NewStringUTF(env, message ? message : "sea-g2p unavailable");
}

// Purpose: close the dictionary handle on engine release.
JNIEXPORT void JNICALL
Java_com_nekospeak_tts_engine_vieneu_SeaG2pNative_nativeClose(
        JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    if (g_handle && g_close) g_close(g_handle);
    g_handle = NULL;
}
