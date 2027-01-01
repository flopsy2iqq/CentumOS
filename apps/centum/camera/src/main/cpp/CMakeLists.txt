cmake_minimum_required(VERSION 3.22)
project(stack CXX)
set(CMAKE_CXX_STANDARD 17)
add_library(stack SHARED stack.cpp jni.cpp)
# The default of a debug build would make the sum of the pictures ten times slower.
target_compile_options(stack PRIVATE -O3 -Wall -Wextra -Werror -fno-math-errno -fno-trapping-math)
target_link_options(stack PRIVATE -Wl,-z,max-page-size=16384)
