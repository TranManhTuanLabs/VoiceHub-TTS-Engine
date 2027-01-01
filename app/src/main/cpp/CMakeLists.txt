cmake_minimum_required(VERSION 3.22.1)

project("nekospeak")

# Log library
find_library(
        log-lib
        log
)

include_directories(include)

# =====================
# eSpeak-ng wrapper (existing)
# =====================
add_library(
        nekospeak
        SHARED
        espeak_wrapper.c
)

target_link_libraries(
        nekospeak
        # espeak-ng # Can we link directly if it's in jniLibs?
        # Usually need import target or just pass -lespeak-ng
        ${log-lib}
)

# For now, we will use dlopen in wrapper or try to link at build time if .so is available
# Preferred: Link at build time. We need to Import libttsespeak.so (which contains espeak-ng)
add_library(libespeak-ng SHARED IMPORTED)
set_target_properties(libespeak-ng PROPERTIES IMPORTED_LOCATION
    ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libttsespeak.so)

target_link_libraries(
        nekospeak
        libespeak-ng
        ${log-lib}
)

# =====================
# Open JTalk (pre-compiled library)
# =====================
# Using pre-compiled libopenjtalk.so instead of building from source
# due to Android NDK compatibility issues with MeCab library

# Only define Open JTalk target for architectures that have precompiled binaries
if (ANDROID_ABI STREQUAL "arm64-v8a" OR ANDROID_ABI STREQUAL "x86_64")
    # Import pre-compiled Open JTalk library
    add_library(libopenjtalk SHARED IMPORTED)
    set_target_properties(libopenjtalk PROPERTIES
        IMPORTED_LOCATION ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libopenjtalk.so
    )

    # Build JNI wrapper as shared library
    add_library(
            openjtalk
            SHARED
            openjtalk_wrapper.c
    )

    # The wrapper MUST NOT be called libopenjtalk.so: jniLibs/ already ships the
    # pre-compiled libopenjtalk.so (the pure open_jtalk engine), and AGP's native
    # library merge silently keeps the jniLibs file and DROPS the CMake output when
    # both share a filename. That is how the JNI entry points went missing from the
    # APK. A unique output name lets both land in lib/<abi>/: the wrapper loads the
    # pre-compiled engine it links against, and System.loadLibrary("openjtalkjni")
    # resolves the Java_com_nekospeak_tts_engine_OpenJtalkWrapper_* symbols.
    set_target_properties(openjtalk PROPERTIES OUTPUT_NAME "openjtalkjni")

    # Link JNI wrapper with pre-compiled library
    target_link_libraries(
            openjtalk
            libopenjtalk
            ${log-lib}
    )

    # Include directories for Open JTalk headers (for compilation only)
    # Note: The pre-compiled library is already built, we only need headers
    set(OPEN_JTALK_HEADERS_DIR ${CMAKE_SOURCE_DIR}/open_jtalk/src)
    include_directories(
            ${OPEN_JTALK_HEADERS_DIR}
            ${OPEN_JTALK_HEADERS_DIR}/mecab/src
            ${OPEN_JTALK_HEADERS_DIR}/text2mecab
            ${OPEN_JTALK_HEADERS_DIR}/mecab2njd
            ${OPEN_JTALK_HEADERS_DIR}/njd
            ${OPEN_JTALK_HEADERS_DIR}/njd_set_pronunciation
            ${OPEN_JTALK_HEADERS_DIR}/njd_set_digit
            ${OPEN_JTALK_HEADERS_DIR}/njd_set_accent_phrase
            ${OPEN_JTALK_HEADERS_DIR}/njd_set_accent_type
            ${OPEN_JTALK_HEADERS_DIR}/njd_set_long_vowel
            ${OPEN_JTALK_HEADERS_DIR}/njd_set_unvoiced_vowel
            ${OPEN_JTALK_HEADERS_DIR}/njd2jpcommon
            ${OPEN_JTALK_HEADERS_DIR}/jpcommon
    )
endif()
# Purpose: build the VieNeu sea-g2p JNI wrapper unconditionally for arm64-v8a.
# The EXISTS guard silently dropped libvieneu_g2p.so (and the APK had no
# libsea_g2p_rs.so either), so preview failed with "sea-g2p native library
# unavailable for this ABI". Resolve paths from this file's directory, not
# CMAKE_SOURCE_DIR, and fail configure loudly if the CI-copied prebuilt is absent.
if (ANDROID_ABI STREQUAL "arm64-v8a")
    set(SEA_G2P_RS "${CMAKE_CURRENT_LIST_DIR}/../jniLibs/${ANDROID_ABI}/libsea_g2p_rs.so")
    if (NOT EXISTS "${SEA_G2P_RS}")
        message(FATAL_ERROR "VieNeu sea-g2p prebuilt missing: ${SEA_G2P_RS} (CI must copy libsea_g2p_rs.so into app/src/main/jniLibs/arm64-v8a/ before assemble)")
    endif()
    message(STATUS "VieNeu sea-g2p prebuilt: ${SEA_G2P_RS}")
    add_library(vieneu_g2p SHARED "${CMAKE_CURRENT_LIST_DIR}/sea_g2p_jni.c")
    target_link_libraries(vieneu_g2p ${log-lib} dl)
endif()
