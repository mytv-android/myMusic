cmake_minimum_required(VERSION 3.21.0 FATAL_ERROR)

set(CMAKE_CXX_STANDARD 11)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

project(apeJNI CXX)

set(mac_root "${CMAKE_CURRENT_SOURCE_DIR}/mac")

include_directories(
    "${mac_root}/Source/Shared"
    "${mac_root}/Source/MACLib"
    "${mac_root}/Source/MACDll"
)

set(MAC_SHARED_SOURCES
    ${mac_root}/Source/Shared/BufferIO.cpp
    ${mac_root}/Source/Shared/CharacterHelper.cpp
    ${mac_root}/Source/Shared/CircleBuffer.cpp
    ${mac_root}/Source/Shared/CPUFeatures.cpp
    ${mac_root}/Source/Shared/CRC.cpp
    ${mac_root}/Source/Shared/GlobalFunctions.cpp
    ${mac_root}/Source/Shared/MemoryIO.cpp
    ${mac_root}/Source/Shared/Semaphore.cpp
    ${mac_root}/Source/Shared/StdLibFileIO.cpp
    ${mac_root}/Source/Shared/Thread.cpp
    ${mac_root}/Source/Shared/WholeFileIO.cpp
)

set(MAC_DECODER_SOURCES
    ${mac_root}/Source/MACDll/MACDll.cpp
    ${mac_root}/Source/MACDll/stdafx.cpp
    ${mac_root}/Source/MACLib/APEDecompress.cpp
    ${mac_root}/Source/MACLib/APEDecompressCore.cpp
    ${mac_root}/Source/MACLib/APEHeader.cpp
    ${mac_root}/Source/MACLib/APEInfo.cpp
    ${mac_root}/Source/MACLib/APELink.cpp
    ${mac_root}/Source/MACLib/APETag.cpp
    ${mac_root}/Source/MACLib/BitArray.cpp
    ${mac_root}/Source/MACLib/FloatTransform.cpp
    ${mac_root}/Source/MACLib/Interim.cpp
    ${mac_root}/Source/MACLib/MACLib.cpp
    ${mac_root}/Source/MACLib/MACProgressHelper.cpp
    ${mac_root}/Source/MACLib/MD5.cpp
    ${mac_root}/Source/MACLib/NewPredictor.cpp
    ${mac_root}/Source/MACLib/NNFilter.cpp
    ${mac_root}/Source/MACLib/NNFilterGeneric.cpp
    ${mac_root}/Source/MACLib/Prepare.cpp
    ${mac_root}/Source/MACLib/UnBitArray.cpp
    ${mac_root}/Source/MACLib/UnBitArrayBase.cpp
    ${mac_root}/Source/MACLib/WAVInputSource.cpp
)

set(MAC_OLD_SOURCES
    ${mac_root}/Source/MACLib/Old/AntiPredictorExtraHighOld.cpp
    ${mac_root}/Source/MACLib/Old/AntiPredictorFastOld.cpp
    ${mac_root}/Source/MACLib/Old/AntiPredictorHighOld.cpp
    ${mac_root}/Source/MACLib/Old/AntiPredictorNormalOld.cpp
    ${mac_root}/Source/MACLib/Old/AntiPredictorOld.cpp
    ${mac_root}/Source/MACLib/Old/APEDecompressCoreOld.cpp
    ${mac_root}/Source/MACLib/Old/APEDecompressOld.cpp
    ${mac_root}/Source/MACLib/Old/NewPredictorOld.cpp
    ${mac_root}/Source/MACLib/Old/UnBitArrayOld.cpp
    ${mac_root}/Source/MACLib/Old/UnMACOld.cpp
)

set(MAC_SIMD_SOURCES "")
if(ANDROID_ABI STREQUAL "armeabi-v7a")
    list(APPEND MAC_SIMD_SOURCES ${mac_root}/Source/MACLib/NNFilterNeon.cpp)
    set_source_files_properties(${mac_root}/Source/MACLib/NNFilterNeon.cpp
        PROPERTIES COMPILE_FLAGS "-mfpu=neon")
elseif(ANDROID_ABI STREQUAL "arm64-v8a")
    list(APPEND MAC_SIMD_SOURCES ${mac_root}/Source/MACLib/NNFilterNeon.cpp)
elseif(ANDROID_ABI STREQUAL "x86" OR ANDROID_ABI STREQUAL "x86_64")
    list(APPEND MAC_SIMD_SOURCES
        ${mac_root}/Source/MACLib/NNFilterSSE2.cpp
        ${mac_root}/Source/MACLib/NNFilterSSE4.1.cpp
        ${mac_root}/Source/MACLib/NNFilterAVX2.cpp
        ${mac_root}/Source/MACLib/NNFilterAVX512.cpp)
    set_source_files_properties(${mac_root}/Source/MACLib/NNFilterSSE2.cpp
        PROPERTIES COMPILE_FLAGS "-msse2")
    set_source_files_properties(${mac_root}/Source/MACLib/NNFilterSSE4.1.cpp
        PROPERTIES COMPILE_FLAGS "-msse4.1")
    set_source_files_properties(${mac_root}/Source/MACLib/NNFilterAVX2.cpp
        PROPERTIES COMPILE_FLAGS "-mavx2")
    set_source_files_properties(${mac_root}/Source/MACLib/NNFilterAVX512.cpp
        PROPERTIES COMPILE_FLAGS "-mavx512dq -mavx512bw")
endif()

add_library(apeJNI SHARED
    ape_jni.cpp
    ${MAC_SHARED_SOURCES}
    ${MAC_DECODER_SOURCES}
    ${MAC_OLD_SOURCES}
    ${MAC_SIMD_SOURCES})

target_compile_definitions(apeJNI PRIVATE PLATFORM_ANDROID)
target_compile_options(apeJNI PRIVATE -fexceptions -frtti -Wno-unused-parameter)

find_library(android_log_lib log)
target_link_libraries(apeJNI PRIVATE ${android_log_lib})

# Android 15+ 的 16KB 页设备要求 LOAD 段按 16KB 对齐。
target_link_options(apeJNI PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")
