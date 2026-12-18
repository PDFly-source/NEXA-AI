// JNI bridge is implemented in the next native integration commit.
// Keep this placeholder compilable while CMake and the pinned upstream build are wired.
#include <jni.h>
extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *, void *) { return JNI_VERSION_1_6; }
