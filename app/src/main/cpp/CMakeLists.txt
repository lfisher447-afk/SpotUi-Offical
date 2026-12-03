cmake_minimum_required(VERSION 3.22.1)
project(novaac_native LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Minimal Apache-2.0 Mbed TLS 3.6.3 crypto static target (AES-256-GCM + ARMv8 AESCE + SHA-256)
add_library(mbedtls_crypto STATIC
    third_party/mbedtls/library/aes.c
    third_party/mbedtls/library/aesce.c
    third_party/mbedtls/library/aesni.c
    third_party/mbedtls/library/gcm.c
    third_party/mbedtls/library/cipher.c
    third_party/mbedtls/library/cipher_wrap.c
    third_party/mbedtls/library/sha256.c
    third_party/mbedtls/library/constant_time.c
    third_party/mbedtls/library/platform.c
    third_party/mbedtls/library/platform_util.c
)

target_include_directories(mbedtls_crypto
    PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/third_party
        ${CMAKE_CURRENT_SOURCE_DIR}/third_party/mbedtls/include
    PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/third_party/mbedtls/library
)

target_compile_definitions(mbedtls_crypto
    PUBLIC
        MBEDTLS_CONFIG_FILE="novaac_mbedtls_config.h"
)

target_compile_options(mbedtls_crypto PRIVATE -O3 -fvisibility=hidden)

add_library(novaac_native SHARED
    errors.cpp
    buffer_pool.cpp
    sha256.cpp
    crypto_gcm.cpp
    file_io.cpp
    pipeline.cpp
    novaac_jni.cpp
)

target_include_directories(novaac_native PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/mbedtls/include
)

target_compile_definitions(novaac_native PRIVATE
    MBEDTLS_CONFIG_FILE="novaac_mbedtls_config.h"
)

target_compile_options(novaac_native PRIVATE
    -O3
    -fvisibility=hidden
    -Wall
    -Wextra
    -Wno-unused-parameter
)

# Android API 35+/36 16 KB ELF page alignment requirement
target_link_options(novaac_native PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,common-page-size=16384
)

find_library(log-lib log)
find_library(z-lib z)

target_link_libraries(novaac_native
    PRIVATE
        mbedtls_crypto
        ${log-lib}
        ${z-lib}
        android
)
