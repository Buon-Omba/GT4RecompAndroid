# libmain.so di GT4 per Android (arm64): SDL2 dai sorgenti, il runtime di ps2-native-recomp e il C++
# generato per GT4 (PS2_GENERATED), wgpu-native per Android (Vulkan). Gradle costruisce solo i target
# "main" e "SDL2" (app/build.gradle), così gli strumenti e i test del ricompilatore restano fuori.
cmake_minimum_required(VERSION 3.22)
project(gt4android C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT PS2_RECOMP_DIR OR NOT PS2_GENERATED OR NOT GT4_THIRD_PARTY)
    message(FATAL_ERROR "servono -DPS2_RECOMP_DIR, -DPS2_GENERATED e -DGT4_THIRD_PARTY (app/build.gradle)")
endif()

# SDL2 come libreria condivisa (libSDL2.so, caricata da SDLActivity prima di libmain.so)
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
add_subdirectory("${GT4_THIRD_PARTY}/SDL2" sdl2)

# il ricompilatore: definisce ps2runtime e ps2game (il codice di GT4 tradotto)
set(PS2_WGPU_DIR "${GT4_THIRD_PARTY}/wgpu" CACHE PATH "" FORCE)
add_subdirectory("${PS2_RECOMP_DIR}" recomp)

set(HOST "${PS2_RECOMP_DIR}/host")
add_library(main SHARED
    android_main.cpp
    android_touch.cpp
    "${HOST}/main.cpp"
    "${HOST}/crash.cpp"
    "${HOST}/window.cpp"
    "${HOST}/keymap.cpp"
    "${HOST}/quickmenu.cpp"
    "${HOST}/stretch.cpp")
# il main del ricompilatore diventa ps2_host_main: SDL_main (android_main.cpp) lo chiama
set_source_files_properties("${HOST}/main.cpp" PROPERTIES COMPILE_DEFINITIONS "main=ps2_host_main")
target_compile_definitions(main PRIVATE PS2_WINDOW)
target_include_directories(main PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}" "${HOST}")
target_link_libraries(main PRIVATE ps2game ps2runtime SDL2 android log)
