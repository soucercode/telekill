cmake_minimum_required(VERSION 3.18)
project(telekill C)

add_library(telekill SHARED
        telekill.c
        mem.c
        mods.c
        profile.c
        kv.c)

target_compile_options(telekill PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden)
target_link_libraries(telekill log m)
