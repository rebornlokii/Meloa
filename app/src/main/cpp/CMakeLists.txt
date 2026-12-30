cmake_minimum_required(VERSION 3.22.1)
project(meloa_dsp LANGUAGES CXX)

add_library(meloa_dsp SHARED equalizer_neon.cpp)

target_compile_features(meloa_dsp PRIVATE cxx_std_17)
target_compile_options(meloa_dsp PRIVATE
    -O3
    -fno-math-errno
    -fno-trapping-math
    -fvisibility=hidden
)

# 16 KB page-size alignment for Android 15+ / Android 17 devices.
target_link_options(meloa_dsp PRIVATE -Wl,-z,max-page-size=16384)
