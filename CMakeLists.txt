cmake_minimum_required(VERSION 3.18)
project(vital_android LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# El DSP de Vital es inusable sin optimizar: Release también en assembleDebug.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_RELEASE "-O3 -DNDEBUG")
set(CMAKE_C_FLAGS_RELEASE   "-O3 -DNDEBUG")

# app/src/main/cpp -> main -> src -> app -> raíz del repo
get_filename_component(REPO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)

# Mismo motor estático (libVitalEngine) que ya compila el workflow de iOS.
add_subdirectory(${REPO_ROOT}/cpp ${CMAKE_CURRENT_BINARY_DIR}/vital_engine)

find_package(oboe REQUIRED CONFIG)

add_library(vital_jni SHARED jni_bridge_.cpp)

target_link_libraries(vital_jni
    VitalEngine
    oboe::oboe
    android
    log)
