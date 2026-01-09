cmake_minimum_required(VERSION 3.22.1)

project("realitylink_native")

# Set C++ standard
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Find Vulkan
find_package(Vulkan REQUIRED)

# Include directories
include_directories(
    ${CMAKE_SOURCE_DIR}/include
    ${Vulkan_INCLUDE_DIRS}
)

# Source files
set(SOURCES
    realitylink_native.cpp
    gaussian_renderer.cpp
    depth_processor.cpp
)

# Create shared library
add_library(
    realitylink_native
    SHARED
    ${SOURCES}
)

# Link libraries
target_link_libraries(
    realitylink_native
    android
    log
    ${Vulkan_LIBRARIES}
    GLESv3
    EGL
)

# Optimization flags for release
if(CMAKE_BUILD_TYPE STREQUAL "Release")
    target_compile_options(realitylink_native PRIVATE -O3 -ffast-math)
endif()
