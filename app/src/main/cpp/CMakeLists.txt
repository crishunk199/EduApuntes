# Transcripción sin internet con whisper.cpp (C++), para EduApuntes.
#
# whisper.cpp se descarga solo al compilar (FetchContent), así no hay que
# copiar su código al repositorio. La versión queda fija para que todas las
# compilaciones sean iguales.

cmake_minimum_required(VERSION 3.22.1)

# Sin optimizar, Whisper es unas 10 veces más lento. El APK que se publica es
# "debug", así que forzamos Release solo para esta parte en C++.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

project(eduwhisper C CXX)

set(CMAKE_CXX_STANDARD 17)
# whisper se compila como librería estática y se mete dentro de una .so: necesita PIC
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)

# Solo la librería: sin ejemplos, pruebas ni servidor
set(BUILD_SHARED_LIBS      OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL           OFF CACHE BOOL "" FORCE)
set(WHISPER_SDL2           OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS   OFF CACHE BOOL "" FORCE)

# ggml (el motor de cálculo de whisper.cpp):
#  - GGML_NATIVE OFF: compila para ARMv8 genérico (con NEON). Así funciona
#    igual en procesadores viejos (Cortex-A53/A73, como el del Oppo A60) que en
#    los nuevos. Si se usaran instrucciones nuevas, la app se cerraría en los viejos.
#  - GGML_OPENMP OFF: en Android ggml usa sus propios hilos.
set(GGML_NATIVE    OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP    OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    whisper
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG        v1.9.6
    GIT_SHALLOW    TRUE
)
FetchContent_MakeAvailable(whisper)

add_library(eduwhisper SHARED whisper_jni.cpp)

target_compile_options(eduwhisper PRIVATE -O3 -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(eduwhisper PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)

find_library(LOG_LIB log)
target_link_libraries(eduwhisper PRIVATE whisper ${LOG_LIB})
