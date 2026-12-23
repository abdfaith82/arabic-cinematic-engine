cmake_minimum_required(VERSION 3.22)
project(story_llm C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp — GGUF runtime for optional local story model (Qwen3).
# Fetched at CI build time, arm64 only,
# CPU only (no GPU/NPU promises), grammar-constrained JSON output.
include(FetchContent)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
# Pinned 2026-12-22 (was floating master in v1.0/v1.1): this commit's
# include/llama.h verified to expose the LoRA C API used by jni_llm.cpp
# (llama_adapter_lora_init / llama_set_adapters_lora / llama_adapter_lora_free)
# plus every other symbol the bridge calls. No GIT_SHALLOW: shallow fetch of
# a bare commit SHA is not reliable across CMake versions.
FetchContent_Declare(llama
  GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
  GIT_TAG 63cce872ae6c8e365c98fd04a39d48d7e88c8366)
FetchContent_MakeAvailable(llama)

add_library(story_llm SHARED jni_llm.cpp)
target_compile_options(mimar_llm PRIVATE -O3)
target_link_libraries(story_llm PRIVATE llama ggml android log)
