# Disposable Whisper / GGML Android compatibility harness

This harness is intentionally separate from the production app CMake target. It tests whether the pinned NEXA llama.cpp checkout can provide the GGML target reused by the pinned whisper.cpp checkout, and whether a small consumer can compile and link against Whisper.

## Pins under evaluation

- llama.cpp: `a537382b2dbc91d3b8bb15c33c0b0b813299b0e0`
- whisper.cpp: `c331e9ca30b539cb5104150cabd654b6d6cd011c`

These are source-audit pins, not yet approved production dependencies.

## Configure and build

Run from a clean checkout with the Android NDK installed and both source trees checked out at the exact revisions above:

```sh
cmake -S android-native/whisper-compat -B build/whisper-compat \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-26 \
  -DLLAMA_CPP_DIR="$PWD/android-native/llama.cpp" \
  -DWHISPER_CPP_DIR="$PWD/.deps/whisper.cpp"
cmake --build build/whisper-compat --target nexa-whisper-link-probe --parallel 2
```

## What a pass proves

- llama.cpp creates the GGML target before Whisper is added.
- Whisper configuration reuses that target without redirecting it to a second GGML source directory.
- The Whisper library and a small consumer compile and link with the Android NDK.

## What a pass does not prove

It does not prove inference correctness, model suitability, Assamese/Hindi/English accuracy, ABI compatibility across every possible translation unit, Android 16 device performance, microphone lifecycle correctness, or readiness to remove Vosk/SpeechRecognizer. Those remain separate gates.

Do not wire JNI or change the app's production CMake path until this harness passes in CI.
