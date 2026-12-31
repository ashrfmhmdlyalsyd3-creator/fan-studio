cmake_minimum_required(VERSION 3.22)
project(fanmp3 C)
# LAME (LGPL) is downloaded by tools/get_lame.sh and built as a separate shared library.
file(GLOB LAME_SOURCES lame/libmp3lame/*.c)
add_library(mp3lame SHARED ${LAME_SOURCES})
target_include_directories(mp3lame PUBLIC lame/include PRIVATE lame/libmp3lame)
target_compile_definitions(mp3lame PRIVATE STDC_HEADERS HAVE_STDINT_H HAVE_STDLIB_H HAVE_STRING_H HAVE_LIMITS_H
    ieee754_float32_t=float ieee754_float64_t=double)
target_compile_options(mp3lame PRIVATE -O3 -w)
target_link_libraries(mp3lame m)
add_library(fanmp3 SHARED fanmp3.c)
target_link_libraries(fanmp3 mp3lame)
# RNNoise (BSD-3, xiph/rnnoise v0.1.1): neural noise suppression for voice.
file(GLOB RNNOISE_SOURCES rnnoise/src/*.c)
add_library(fanrn SHARED fanrn.c ${RNNOISE_SOURCES})
target_include_directories(fanrn PRIVATE rnnoise/include rnnoise/src)
target_compile_options(fanrn PRIVATE -O3 -w)
target_link_libraries(fanrn m)
