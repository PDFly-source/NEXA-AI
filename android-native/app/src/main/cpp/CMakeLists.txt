cmake_minimum_required(VERSION 3.22.1)
project(nexa_llama LANGUAGES C CXX)

set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)

set(LLAMA_CPP_DIR "${CMAKE_CURRENT_LIST_DIR}/../../../../llama.cpp")
if(NOT EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "llama.cpp submodule missing. Initialize android-native/llama.cpp before configuring.")
endif()
add_subdirectory("${LLAMA_CPP_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/llama.cpp")

add_library(nexa-llama SHARED nexa_llama_jni.cpp)
target_compile_features(nexa-llama PRIVATE cxx_std_17)
target_include_directories(nexa-llama PRIVATE "${LLAMA_CPP_DIR}/include")
target_link_libraries(nexa-llama PRIVATE llama android log)

# Keep Whisper pinned and isolated as an STT library while reusing the GGML
# target already created by the pinned llama.cpp subdirectory above.
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS_3RD_PARTY OFF CACHE BOOL "" FORCE)
set(WHISPER_COREML OFF CACHE BOOL "" FORCE)
set(WHISPER_OPENVINO OFF CACHE BOOL "" FORCE)
set(WHISPER_VULKAN OFF CACHE BOOL "" FORCE)
set(WHISPER_CUDA OFF CACHE BOOL "" FORCE)
set(WHISPER_METAL OFF CACHE BOOL "" FORCE)
set(WHISPER_OPENMP OFF CACHE BOOL "" FORCE)
set(WHISPER_FFMPEG OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)

# Use the exact source checkout supplied by CI/developer setup. This avoids
# nested FetchContent git clones, which can fail under GitHub Actions credentials.
set(WHISPER_CPP_DIR "${CMAKE_CURRENT_LIST_DIR}/../../../../../.deps/whisper.cpp")
if(NOT EXISTS "${WHISPER_CPP_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "Pinned whisper.cpp source missing at ${WHISPER_CPP_DIR}. Check out the pinned source into .deps/whisper.cpp before configuring.")
endif()
add_subdirectory("${WHISPER_CPP_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/whisper.cpp")

if(NOT TARGET whisper)
    message(FATAL_ERROR "Pinned whisper.cpp did not provide the expected whisper target")
endif()

add_library(nexa-whisper SHARED nexa_whisper_jni.cpp)
target_compile_features(nexa-whisper PRIVATE cxx_std_17)
target_include_directories(nexa-whisper PRIVATE
    "${whisper_cpp_SOURCE_DIR}/include"
)
target_link_libraries(nexa-whisper PRIVATE whisper android log)
