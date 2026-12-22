// Shared helpers for the JNI bridge.
#pragma once

#include "log.h"

#include <jni.h>

#include <string>

namespace teclado {

// Converts a Java string to UTF-8 without relying on JNI's "modified UTF-8",
// which breaks characters outside the BMP (emoji) and embedded NULs.
std::string to_utf8(JNIEnv * env, jstring str);

// Creates a Java string from (possibly partial) UTF-8 bytes. Invalid sequences
// are dropped instead of crashing the VM like NewStringUTF would.
jstring to_jstring(JNIEnv * env, const std::string & utf8);

} // namespace teclado
