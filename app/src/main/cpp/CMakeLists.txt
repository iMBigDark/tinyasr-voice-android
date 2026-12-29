cmake_minimum_required(VERSION 3.22.1)
project(tinyasr_jni C)

set(TINYASR_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/tinyasr" CACHE PATH "Path to dkaraush/tinyasr checkout")
set(TINYASR_LIB "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}/libtinyasr.a")

if(EXISTS "${TINYASR_LIB}")
    add_library(tinyasr STATIC IMPORTED)
    set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION "${TINYASR_LIB}")
else()
    message(FATAL_ERROR "Missing ${TINYASR_LIB}. Build libtinyasr.a for ${ANDROID_ABI} with `cargo build --release --features c-api --target aarch64-linux-android` first.")
endif()

add_library(tinyasr_jni SHARED tinyasr_jni.c)

target_include_directories(tinyasr_jni PRIVATE "${TINYASR_ROOT}/include")

find_library(log-lib log)
target_link_libraries(tinyasr_jni
    tinyasr
    m
    dl
    ${log-lib}
)
