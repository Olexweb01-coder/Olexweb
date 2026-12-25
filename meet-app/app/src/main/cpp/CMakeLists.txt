cmake_minimum_required(VERSION 3.22.1)
project(meetseal C CXX)
add_library(meetseal SHARED seal.cpp)
target_compile_options(meetseal PRIVATE -O2 -fno-exceptions -fno-rtti -fvisibility=hidden)
target_link_libraries(meetseal log)

# MP3 recordings: LAME 3.100 (lame/COPYING, LGPL), built for the phone
file(GLOB LAME_SRC lame/*.c)
add_library(meetmp3 SHARED mp3.c ${LAME_SRC})
target_compile_definitions(meetmp3 PRIVATE STDC_HEADERS HAVE_STDINT_H HAVE_LIMITS_H HAVE_STRING_H HAVE_STDLIB_H HAVE_ERRNO_H ieee754_float32_t=float)
target_include_directories(meetmp3 PRIVATE lame)
target_compile_options(meetmp3 PRIVATE -O2 -w -fvisibility=hidden)
target_link_libraries(meetmp3 m)

# background blur: Meet's selfie model (assets/seg.bin) and the soft background, on the phone
add_library(meetblur SHARED seg.c)
target_compile_options(meetblur PRIVATE -O3 -fvisibility=hidden)
target_link_libraries(meetblur m)
