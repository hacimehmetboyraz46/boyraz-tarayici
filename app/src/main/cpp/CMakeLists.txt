cmake_minimum_required(VERSION 3.22.1)
project(boyrazmp3 C)

# LAME 3.100 (LGPL) — YouTube sesini MP3'e çevirmek için.
file(GLOB LAME_SRC ${CMAKE_CURRENT_SOURCE_DIR}/lame/*.c)
add_library(boyrazmp3 SHARED lame_jni.c ${LAME_SRC})
target_include_directories(boyrazmp3 PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/lame)
target_compile_definitions(boyrazmp3 PRIVATE
    STDC_HEADERS HAVE_STDINT_H HAVE_LIMITS_H HAVE_INTTYPES_H ieee754_float32_t=float)
target_compile_options(boyrazmp3 PRIVATE -O2 -w)
target_link_libraries(boyrazmp3 m)
