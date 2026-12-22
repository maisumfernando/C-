# The engine: ggml + llama.cpp + whisper.cpp/parakeet.cpp + our core. Shared by the app and the bench.
get_filename_component(THIRD_PARTY ${CMAKE_CURRENT_LIST_DIR}/../../../../third_party ABSOLUTE)
set(LLAMA_DIR   ${THIRD_PARTY}/llama.cpp)
set(WHISPER_DIR ${THIRD_PARTY}/whisper.cpp)
set(CORE_DIR    ${CMAKE_CURRENT_LIST_DIR}/core)

if (NOT EXISTS ${LLAMA_DIR}/CMakeLists.txt OR NOT EXISTS ${WHISPER_DIR}/src/whisper.cpp)
    message(FATAL_ERROR "Submodules missing. Run: git submodule update --init --recursive")
endif()

add_subdirectory(${LLAMA_DIR} ${CMAKE_CURRENT_BINARY_DIR}/build-llama)

file(STRINGS ${WHISPER_DIR}/CMakeLists.txt _wv REGEX "^set\\(WHISPER_VERSION_(MAJOR|MINOR|PATCH) [0-9]+\\)")
string(REGEX REPLACE "[^0-9;]" "" _wv "${_wv}")
string(REPLACE ";" "." WHISPER_VERSION "${_wv}")
message(STATUS "whisper.cpp version: ${WHISPER_VERSION}")

# whisper.cpp and parakeet.cpp are compiled against the same ggml as llama.cpp (one copy of the
# library, one set of CPU kernels). unit_*.cpp include them to attach our thread pool.
add_library(motor STATIC
    ${CORE_DIR}/cpu.cpp
    ${CORE_DIR}/asr.cpp
    ${CORE_DIR}/llm.cpp
    ${CORE_DIR}/unit_whisper.cpp
    ${CORE_DIR}/unit_parakeet.cpp
    ${WHISPER_DIR}/src/aneforge/whisper-aneforge.cpp
)
target_include_directories(motor
    PUBLIC  ${CORE_DIR} ${WHISPER_DIR}/include ${LLAMA_DIR}/include ${LLAMA_DIR}/ggml/include
    PRIVATE ${WHISPER_DIR}/src ${LLAMA_DIR}/common ${LLAMA_DIR}/src)
target_compile_definitions(motor PRIVATE WHISPER_VERSION="${WHISPER_VERSION}" PARAKEET_VERSION="${WHISPER_VERSION}")
target_compile_options(motor PRIVATE -O3 -fvisibility=hidden -fvisibility-inlines-hidden
    -fstack-protector-strong -Wformat -Werror=format-security -Wno-deprecated-declarations)
target_link_libraries(motor PUBLIC llama llama-common ggml ggml-base)
