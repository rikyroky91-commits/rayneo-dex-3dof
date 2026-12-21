cmake_minimum_required(VERSION 3.22.1)
project(rayneoframes C)
add_library(rayneoframes SHARED frames.c)
target_link_libraries(rayneoframes EGL)
