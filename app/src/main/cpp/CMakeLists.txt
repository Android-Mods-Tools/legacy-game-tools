cmake_minimum_required(VERSION 3.22)
project(legacycompat LANGUAGES CXX)
add_library(legacycompat SHARED Compatibility.cpp ElfIdentity.cpp SekaiBpmHook.cpp SekaiLifeHook.cpp SekaiFlowHook.cpp SekaiReadyHook.cpp)
target_compile_features(legacycompat PRIVATE cxx_std_20)
target_compile_options(legacycompat PRIVATE -Wall -Wextra -Werror -fvisibility=hidden)
set(export_map "${CMAKE_CURRENT_SOURCE_DIR}/legacycompat.map")
set_property(TARGET legacycompat APPEND PROPERTY LINK_DEPENDS "${export_map}")
target_link_options(legacycompat PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,--exclude-libs,ALL
    "-Wl,--version-script=${export_map}")
target_link_libraries(legacycompat PRIVATE log dl)
