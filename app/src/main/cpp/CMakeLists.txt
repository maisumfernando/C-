cmake_minimum_required(VERSION 3.22)
project(teclado LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# On arm64 ggml is built with one CPU backend per micro-architecture level (armv8.0 ... armv9.2 +
# SME) and the best one for the phone is picked at runtime, so the same APK is both compatible with
# older phones and fully optimised on flagships. OpenMP is off on purpose: our own thread pool
# (core/cpu.cpp) keeps the work on the fast cores and avoids a second thread runtime.
if (ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
else()
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
endif()
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)

include(${CMAKE_CURRENT_LIST_DIR}/motor.cmake)
target_link_libraries(motor PUBLIC log)

add_library(teclado SHARED jni_onload.cpp jni_whisper.cpp jni_llm.cpp)

# Hardening: stack protector, fortified libc calls, format-string checks, full RELRO,
# non-executable stack and hidden symbols (only the JNI entry points are exported).
target_compile_options(teclado PRIVATE
    -O3 -fvisibility=hidden -fvisibility-inlines-hidden
    -fstack-protector-strong -D_FORTIFY_SOURCE=2
    -Wformat -Werror=format-security
    -Wno-deprecated-declarations)

target_link_libraries(teclado PRIVATE motor android log)
target_link_options(teclado PRIVATE
    -Wl,--gc-sections
    -Wl,-z,relro -Wl,-z,now -Wl,-z,noexecstack
    -Wl,-z,max-page-size=16384)
