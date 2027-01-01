// Purpose: JNI bridge from SeaG2pNative to the sea-g2p Rust C ABI.
#include <jni.h>
#include <dlfcn.h>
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
static SeaPhonemizeFn g_phonemize = NULL;
static SeaFreeFn g_free = NULL;
static SeaCloseFn g_close = NULL;
static SeaErrorFn g_error = NULL;

// Purpose: load libsea_g2p_rs.so and open the dictionary once.
JNIEXPORT jboolean JNICALL
Java_com_nekospeak_tts_engine_vieneu_SeaG2pNative_nativeOpen(
        JNIEnv *env, jobject thiz, jstring dict_path) {
    (void) thiz;
    if (g_handle) return JNI_TRUE;
    if (!g_library) {
        // Purpose: the Rust library ships beside this wrapper in jniLibs.
        g_library = dlopen("libsea_g2p_rs.so", RTLD_NOW | RTLD_LOCAL);
        if (!g_library) return JNI_FALSE;
        SeaOpenFn sea_open = (SeaOpenFn) dlsym(g_library, "sea_g2p_open");
        g_phonemize = (SeaPhonemizeFn) dlsym(g_library, "sea_g2p_phonemize");
        g_free = (SeaFreeFn) dlsym(g_library, "sea_g2p_string_free");
        g_close = (SeaCloseFn) dlsym(g_library, "sea_g2p_close");
        g_error = (SeaErrorFn) dlsym(g_library, "sea_g2p_last_error");
        if (!sea_open || !g_phonemize || !g_free) return JNI_FALSE;
        const char *path = (*env)->GetStringUTFChars(env, dict_path, NULL);
        g_handle = sea_open(path);
        (*env)->ReleaseStringUTFChars(env, dict_path, path);
    }
    return g_handle ? JNI_TRUE : JNI_FALSE;
}

// Purpose: phonemize one text chunk with punctuation normalisation.
JNIEXPORT jstring JNICALL
Java_com_nekospeak_tts_engine_vieneu_SeaG2pNative_nativePhonemize(
        JNIEnv *env, jobject thiz, jstring text) {
    (void) thiz;
    if (!g_handle || !g_phonemize) return NULL;
    const char *input = (*env)->GetStringUTFChars(env, text, NULL);
    char *result = g_phonemize(g_handle, input, 1);
    (*env)->ReleaseStringUTFChars(env, text, input);
    if (!result) return NULL;
    jstring output = (*env)->NewStringUTF(env, result);
    g_free(result);
    return output;
}

// Purpose: surface the Rust-side error message to Kotlin.
JNIEXPORT jstring JNICALL
Java_com_nekospeak_tts_engine_vieneu_SeaG2pNative_nativeLastError(
        JNIEnv *env, jobject thiz) {
    (void) thiz;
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
