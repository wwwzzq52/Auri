cmake_minimum_required(VERSION 3.22.1)
project("calmbuds_rnnoise")

# Phase 3:
# 1. Place RNNoise source files under app/src/main/cpp/rnnoise/
# 2. Add them to add_library below and link in app/build.gradle.kts

add_library(
    calmbuds_rnnoise
    SHARED
    rnnoise_jni.cpp
)

find_library(log-lib log)

target_link_libraries(
    calmbuds_rnnoise
    ${log-lib}
)
