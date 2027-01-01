# NEXA release keep rules.
#
# v1.0.7 shipped with isMinifyEnabled = false, so R8 is NOT what broke that build (the Self Test
# hang and the doubled typed message were plain logic bugs). These rules exist so the release
# variant can be shrunk safely the day minify is switched on: every reflective surface that the
# app depends on at runtime is pinned here.

# NEXA itself: Compose entry points, services declared in the manifest and anything the shell
# reaches by name.
-keep class ai.nexa.personal.** { *; }
-keepclassmembers class ai.nexa.personal.** { *; }

# Vosk offline engine + JNA native bridge. JNA resolves the interface by reflection and the model
# loader reflects over org.vosk types, so both packages must survive shrinking untouched.
-keep class org.vosk.** { *; }
-keep class org.vosk.**$* { *; }
-dontwarn org.vosk.**
-keep class com.sun.jna.** { *; }
-keep class com.sun.jna.**$* { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-dontwarn com.sun.jna.**
-keep class * implements com.sun.jna.Library { *; }

# HTTP + JSON: OkHttp/Okio are reflection-free but their optional platform hooks are not.
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class org.json.** { *; }

# Coroutines and Compose runtime touch their own internals by name.
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**

# EncryptedSharedPreferences (androidx.security) reflects over Tink keys.
-keep class androidx.security.crypto.** { *; }
-dontwarn androidx.security.crypto.**

# Keep line numbers useful in a crash report without leaking the source.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# SQLCipher, Room 3, and ObjectBox native JNI & generated entity/cursor classes.
-keep class net.sqlcipher.** { *; }
-keep class net.zetetic.** { *; }
-dontwarn net.sqlcipher.**
-dontwarn net.zetetic.**
-keep class io.objectbox.** { *; }
-dontwarn io.objectbox.**
-keep class androidx.room3.** { *; }

# Sherpa-ONNX and ONNX Runtime JNI bridges.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# CameraX, ML Kit, MediaPipe, and Firebase Auth/Messaging/Credentials.
-keep class androidx.camera.** { *; }
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**
-keep class com.google.firebase.** { *; }
-keep class androidx.credentials.** { *; }
-dontwarn androidx.credentials.**

