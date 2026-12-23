cmake_minimum_required(VERSION 3.22)
project(story_llm C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp — GGUF runtime for optional local story model (Qwen3).
# Real inference arm64-v8a only (llama.cpp ggml does not build for
# armeabi-v7a here: vld1q_f16). Other ABIs get a stub library so the
# universal APK still installs; StoryLlmNative.available is false
# there and the UI says so honestly. CPU only, grammar JSON output.
if(ANDROID_ABI STREQUAL "arm64-v8a")
  include(FetchContent)
  set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
  set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
  set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
  set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
  set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
  set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
  set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
  set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
  # Pinned llama.cpp commit (same as Mimar, verified JNI symbols).
  FetchContent_Declare(llama
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG 63cce872ae6c8e365c98fd04a39d48d7e88c8366)
  FetchContent_MakeAvailable(llama)
  add_library(story_llm SHARED jni_llm.cpp)
  target_compile_options(story_llm PRIVATE -O3)
  target_link_libraries(story_llm PRIVATE llama ggml android log)
else()
  add_library(story_llm SHARED stub.cpp)
  target_link_libraries(story_llm PRIVATE android log)
endif()
