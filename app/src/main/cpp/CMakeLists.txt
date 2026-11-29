cmake_minimum_required(VERSION 3.22.1)
project(gemma_jni C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# 移动端只保留 CPU 推理与 mtmd 音频能力，不编译命令行、测试和视频模块。
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_SUBPROCESS OFF CACHE BOOL "" FORCE)
set(LLAMA_LLGUIDANCE OFF CACHE BOOL "" FORCE)
set(MTMD_VIDEO OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)

set(LLAMA_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../third_party/llama.cpp")
add_subdirectory("${LLAMA_ROOT}" llama_build)

# llama.cpp 的 Unity 源文件使用绝对路径 #include，在 Windows 中文路径下会被错误转码。
set_target_properties(llama mtmd llama-common PROPERTIES UNITY_BUILD OFF)

add_library(gemma_jni SHARED gemma_jni.cpp)
target_include_directories(gemma_jni PRIVATE
    "${LLAMA_ROOT}/include"
    "${LLAMA_ROOT}/common"
    "${LLAMA_ROOT}/tools/mtmd"
    "${LLAMA_ROOT}/ggml/include"
)
target_link_libraries(gemma_jni PRIVATE llama-common mtmd android log)
target_compile_options(gemma_jni PRIVATE -O3 -fvisibility=hidden)
