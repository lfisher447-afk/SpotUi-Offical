#ifndef NOVAAC_CRYPTO_GCM_H
#define NOVAAC_CRYPTO_GCM_H

#include <cstddef>
#include <cstdint>
#include <vector>

#include "mbedtls/gcm.h"

namespace novaac {

/**
 * Reusable per-worker AES-256-GCM context backed by vendored Apache-2.0 Mbed TLS 3.6.3
 * (uses ARMv8 AESCE + PMULL when available via runtime HWCAP).
 */
class Gcm256Context {
public:
    static constexpr size_t kKeyBytes = 32;
    static constexpr size_t kNonceBytes = 12;
    static constexpr size_t kTagBytes = 16;

    Gcm256Context() = default;
    ~Gcm256Context();

    Gcm256Context(const Gcm256Context&) = delete;
    Gcm256Context& operator=(const Gcm256Context&) = delete;

    bool init(const uint8_t key[kKeyBytes]);

    /**
     * Encrypts plaintext into `outCiphertextAndTag` (`plainLen + 16` bytes: ciphertext || 16B GCM tag),
     * matching Java's `AES/GCM/NoPadding` output layout bit-for-bit.
     */
    bool encryptFrame(
        const uint8_t baseNonce[kNonceBytes],
        uint64_t frameIndex,
        const uint8_t* aadHeader,
        size_t aadHeaderLen,
        const uint8_t* plaintext,
        size_t plainLen,
        uint8_t* outCiphertextAndTag,
        size_t outCapacity,
        size_t& outCipherLen
    );

    /**
     * Decrypts & verifies `cipherAndTag` (`plainLen + 16` bytes) in constant time.
     * Returns false on authentication tag failure or size mismatch.
     */
    bool decryptFrame(
        const uint8_t baseNonce[kNonceBytes],
        uint64_t frameIndex,
        const uint8_t* aadHeader,
        size_t aadHeaderLen,
        const uint8_t* cipherAndTag,
        size_t cipherLen,
        uint8_t* outPlaintext,
        size_t outCapacity,
        size_t& outPlainLen
    );

    /** Raw explicit-nonce GCM decrypt (used for NOVAAC8 frames where nonce is stored per frame). */
    bool decryptRaw(
        const uint8_t* nonce,
        size_t nonceLen,
        const uint8_t* aad,
        size_t aadLen,
        const uint8_t* cipherAndTag,
        size_t cipherLen,
        uint8_t* outPlaintext,
        size_t outCapacity,
        size_t& outPlainLen
    );

    static void deriveFrameNonce(
        const uint8_t baseNonce[kNonceBytes],
        uint64_t frameIndex,
        uint8_t outNonce[kNonceBytes]
    );

    static void writeBigEndian64(uint8_t* dst, uint64_t value);
    static void writeBigEndian32(uint8_t* dst, uint32_t value);
    static uint64_t readBigEndian64(const uint8_t* src);
    static uint32_t readBigEndian32(const uint8_t* src);

private:
    mbedtls_gcm_context ctx_{};
    bool initialized_ = false;
    std::vector<uint8_t> aadScratch_;
};

/** Executes an in-memory round-trip and tamper-detection self-test. */
bool runGcmSelfTest();

}  // namespace novaac

#endif  // NOVAAC_CRYPTO_GCM_H
