cmake_minimum_required(VERSION 3.22.1)
project(pitwall_hud_swappy LANGUAGES CXX)
find_package(games-frame-pacing REQUIRED CONFIG)
add_library(pitwall_hud_swappy SHARED hud_swappy.cpp)
target_compile_features(pitwall_hud_swappy PRIVATE cxx_std_17)
# Fail during the later proof build if the pinned AAR does not expose the
# actual expected static Prefab target; never substitute a dummy library.
if(NOT TARGET games-frame-pacing::swappy_static)
    message(FATAL_ERROR "Pinned frame-pacing AAR has no swappy_static Prefab target")
endif()
target_link_libraries(pitwall_hud_swappy PRIVATE games-frame-pacing::swappy_static android EGL log dl GLESv2)
