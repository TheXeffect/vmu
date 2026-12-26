cmake_minimum_required(VERSION 3.10)
project(xvmu C CXX)

# Same define XD's build forces: libevmu returns API errors instead
# of aborting the process on them.
set(EVMU_RESULT_ERROR_ASSERT OFF CACHE BOOL "libevmu: return API errors, do not abort" FORCE)

# Vendored libevmu — verbatim copy of XD's tree (pinned libevmu
# d6f31e4 + the EvmuSio link engine), so XVMU's VMU core and XD's
# are the same code.
add_subdirectory(libevmu)

add_library(xvmu SHARED
    xvmu_jni.cpp
    vmu_link.cpp)   # XD's link transport, verbatim — protocol identity

target_link_libraries(xvmu PRIVATE libLibElysianVMU log)

# XD optimizes the CPU interpreter even in debug builds; mirror it.
target_compile_options(libLibElysianVMU PRIVATE -O2)
