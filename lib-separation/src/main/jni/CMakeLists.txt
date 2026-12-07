cmake_minimum_required(VERSION 3.21.0 FATAL_ERROR)
project(ortbridge C)

# onnxruntime_c_api.h 取自 onnxruntime-android 1.22.0 的 AAR（MIT），版本要和运行时下载的 libonnxruntime.so 一致
add_library(ortbridge SHARED ort_bridge.c)
target_include_directories(ortbridge PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/include)
target_link_libraries(ortbridge PRIVATE dl log)
target_link_options(ortbridge PRIVATE "-Wl,-z,max-page-size=16384")
