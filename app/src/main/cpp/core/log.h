// Logging that works both inside the app and in the desktop bench.
#pragma once

#ifdef __ANDROID__
#include <android/log.h>
#define TEC_TAG "TecladoNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TEC_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TEC_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TEC_TAG, __VA_ARGS__)
#else
#include <cstdio>
#define LOGI(...) (void) 0
#define LOGW(...) (fprintf(stderr, "W: " __VA_ARGS__), fputc('\n', stderr))
#define LOGE(...) (fprintf(stderr, "E: " __VA_ARGS__), fputc('\n', stderr))
#endif
