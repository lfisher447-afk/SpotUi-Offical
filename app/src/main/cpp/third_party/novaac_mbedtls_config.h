#ifndef NOVAAC_MBEDTLS_CONFIG_H
#define NOVAAC_MBEDTLS_CONFIG_H

/* Minimal Mbed TLS 3.6.3 configuration for SpotUI NovaAc streaming AES-256-GCM + SHA-256. */

#define MBEDTLS_CONFIG_VERSION 0x03060300

/* Core platform & zeroize */
#define MBEDTLS_PLATFORM_C
#define MBEDTLS_PLATFORM_UTIL_C

/* Constant-time primitives required by GCM */
#define MBEDTLS_CONSTANT_TIME_C

/* AES-256-GCM + Cipher layer */
#define MBEDTLS_AES_C
#define MBEDTLS_CIPHER_C
#define MBEDTLS_CIPHER_MODE_CTR
#define MBEDTLS_GCM_C

/* Hardware crypto acceleration (checked dynamically at runtime via HWCAP) */
#if defined(__aarch64__) || defined(__arm__)
#define MBEDTLS_AESCE_C
#endif

/* SHA-256 */
#define MBEDTLS_SHA256_C
#if defined(__aarch64__)
#define MBEDTLS_SHA256_USE_ARMV8_A_CRYPTO_IF_PRESENT
#endif

#endif /* NOVAAC_MBEDTLS_CONFIG_H */
