cmake_minimum_required(VERSION 3.22.1)

project(astrl LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(PREBUILT ${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI})

# llama.cpp b12921, built as static archives for ${ANDROID_ABI} (all four ABIs).
foreach(lib llama ggml ggml-cpu ggml-base)
    add_library(${lib} STATIC IMPORTED)
    set_target_properties(${lib} PROPERTIES
        IMPORTED_LOCATION ${PREBUILT}/lib${lib}.a)
endforeach()

add_library(astrl SHARED native-lib.cpp)

target_include_directories(astrl PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/include)

# Static archives need their dependencies repeated for the linker to resolve
# the circular references between libllama and the ggml variants.
target_link_libraries(astrl
    llama
    ggml
    ggml-cpu
    ggml-base
    ggml-cpu
    ggml
    android
    log
    m
    dl)

# 16KB page size 对齐：64 位 ABI NDK r28 已经默认 0x4000；32 位 ABI（armv7/x86）默认还是 0x1000，
# 显式指定 max-page-size 让 loong 链接出来的 libastrl.so 也对齐到 16KB
# （16KB 页设备并不跑 32 位 ABI，这里只是能对的尽量对上）。
target_link_options(astrl PRIVATE "-Wl,-z,max-page-size=16384")
