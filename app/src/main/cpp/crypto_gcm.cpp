#include "crypto_gcm.h"

#include <cstring>

#include "mbedtls/platform_util.h"
#include "sha256.h"

namespace novaac {

Gcm256Context::~Gcm256Context() {
    if (initialized_) {
        mbedtls_gcm_free(&ctx_);
        initialized_ = false;
    }
    if (!aadScratch_.empty()) {
        mbedtls_platform_zeroize(aadScratch_.data(), aadScratch_.size());
    }
}

bool Gcm256Context::init(const uint8_t key[kKeyBytes]) {
    if (key == nullptr) return false;
    if (initialized_) {
        mbedtls_gcm_free(&ctx_);
        initialized_ = false;
    }
    mbedtls_gcm_init(&ctx_);
    int rc = mbedtls_gcm_setkey(&ctx_, MBEDTLS_CIPHER_ID_AES, key, 256);
    if (rc != 0) {
        mbedtls_gcm_free(&ctx_);
        return false;
    }
    initialized_ = true;
    return true;
}

void Gcm256Context::deriveFrameNonce(
    const uint8_t baseNonce[kNonceBytes],
    uint64_t frameIndex,
    uint8_t outNonce[kNonceBytes]
) {
    std::memcpy(outNonce, baseNonce, kNonceBytes);
    for (int offset = 0; offset < 8; ++offset) {
        int pos = static_cast<int>(kNonceBytes) - 1 - offset;
        outNonce[pos] ^= static_cast<uint8_t>((frameIndex >> (offset * 8)) & 0xFFULL);
    }
}

void Gcm256Context::writeBigEndian64(uint8_t* dst, uint64_t value) {
    for (int offset = 0; offset < 8; ++offset) {
        dst[offset] = static_cast<uint8_t>((value >> ((7 - offset) * 8)) & 0xFFULL);
    }
}

void Gcm256Context::writeBigEndian32(uint8_t* dst, uint32_t value) {
    dst[0] = static_cast<uint8_t>((value >> 24) & 0xFFu);
    dst[1] = static_cast<uint8_t>((value >> 16) & 0xFFu);
    dst[2] = static_cast<uint8_t>((value >> 8) & 0xFFu);
    dst[3] = static_cast<uint8_t>(value & 0xFFu);
}

uint64_t Gcm256Context::readBigEndian64(const uint8_t* src) {
    uint64_t v = 0;
    for (int i = 0; i < 8; ++i) {
        v = (v << 8) | static_cast<uint64_t>(src[i]);
    }
    return v;
}

uint32_t Gcm256Context::readBigEndian32(const uint8_t* src) {
    return (static_cast<uint32_t>(src[0]) << 24) |
           (static_cast<uint32_t>(src[1]) << 16) |
           (static_cast<uint32_t>(src[2]) << 8) |
           static_cast<uint32_t>(src[3]);
}

bool Gcm256Context::encryptFrame(
    const uint8_t baseNonce[kNonceBytes],
    uint64_t frameIndex,
    const uint8_t* aadHeader,
    size_t aadHeaderLen,
    const uint8_t* plaintext,
    size_t plainLen,
    uint8_t* outCiphertextAndTag,
    size_t outCapacity,
    size_t& outCipherLen
) {
    if (!initialized_ || baseNonce == nullptr || plaintext == nullptr || outCiphertextAndTag == nullptr) {
        return false;
    }
    if (outCapacity < plainLen + kTagBytes) return false;

    uint8_t nonce[kNonceBytes]{};
    deriveFrameNonce(baseNonce, frameIndex, nonce);

    const uint8_t* aadPtr = nullptr;
    size_t aadTotalLen = 0;
    if (aadHeader != nullptr && aadHeaderLen > 0) {
        aadTotalLen = aadHeaderLen + 8u;
        if (aadScratch_.size() < aadTotalLen) {
            aadScratch_.resize(aadTotalLen);
        }
        std::memcpy(aadScratch_.data(), aadHeader, aadHeaderLen);
        writeBigEndian64(aadScratch_.data() + aadHeaderLen, frameIndex);
        aadPtr = aadScratch_.data();
    }

    int rc = mbedtls_gcm_crypt_and_tag(
        &ctx_,
        MBEDTLS_GCM_ENCRYPT,
        plainLen,
        nonce,
        kNonceBytes,
        aadPtr,
        aadTotalLen,
        plaintext,
        outCiphertextAndTag,
        kTagBytes,
        outCiphertextAndTag + plainLen
    );
    mbedtls_platform_zeroize(nonce, sizeof(nonce));
    if (rc != 0) return false;

    outCipherLen = plainLen + kTagBytes;
    return true;
}

bool Gcm256Context::decryptFrame(
    const uint8_t baseNonce[kNonceBytes],
    uint64_t frameIndex,
    const uint8_t* aadHeader,
    size_t aadHeaderLen,
    const uint8_t* cipherAndTag,
    size_t cipherLen,
    uint8_t* outPlaintext,
    size_t outCapacity,
    size_t& outPlainLen
) {
    if (!initialized_ || baseNonce == nullptr || cipherAndTag == nullptr || outPlaintext == nullptr) {
        return false;
    }
    if (cipherLen < kTagBytes) return false;
    size_t plainLen = cipherLen - kTagBytes;
    if (outCapacity < plainLen) return false;

    uint8_t nonce[kNonceBytes]{};
    deriveFrameNonce(baseNonce, frameIndex, nonce);

    const uint8_t* aadPtr = nullptr;
    size_t aadTotalLen = 0;
    if (aadHeader != nullptr && aadHeaderLen > 0) {
        aadTotalLen = aadHeaderLen + 8u;
        if (aadScratch_.size() < aadTotalLen) {
            aadScratch_.resize(aadTotalLen);
        }
        std::memcpy(aadScratch_.data(), aadHeader, aadHeaderLen);
        writeBigEndian64(aadScratch_.data() + aadHeaderLen, frameIndex);
        aadPtr = aadScratch_.data();
    }

    int rc = mbedtls_gcm_auth_decrypt(
        &ctx_,
        plainLen,
        nonce,
        kNonceBytes,
        aadPtr,
        aadTotalLen,
        cipherAndTag + plainLen,
        kTagBytes,
        cipherAndTag,
        outPlaintext
    );
    mbedtls_platform_zeroize(nonce, sizeof(nonce));
    if (rc != 0) return false;

    outPlainLen = plainLen;
    return true;
}

bool Gcm256Context::decryptRaw(
    const uint8_t* nonce,
    size_t nonceLen,
    const uint8_t* aad,
    size_t aadLen,
    const uint8_t* cipherAndTag,
    size_t cipherLen,
    uint8_t* outPlaintext,
    size_t outCapacity,
    size_t& outPlainLen
) {
    if (!initialized_ || nonce == nullptr || cipherAndTag == nullptr || outPlaintext == nullptr) {
        return false;
    }
    if (cipherLen < kTagBytes) return false;
    size_t plainLen = cipherLen - kTagBytes;
    if (outCapacity < plainLen) return false;

    int rc = mbedtls_gcm_auth_decrypt(
        &ctx_,
        plainLen,
        nonce,
        nonceLen,
        aad,
        aadLen,
        cipherAndTag + plainLen,
        kTagBytes,
        cipherAndTag,
        outPlaintext
    );
    if (rc != 0) return false;
    outPlainLen = plainLen;
    return true;
}

bool runGcmSelfTest() {
    uint8_t key[32];
    uint8_t nonce[12];
    for (size_t i = 0; i < 32; ++i) key[i] = static_cast<uint8_t>(i * 7u + 3u);
    for (size_t i = 0; i < 12; ++i) nonce[i] = static_cast<uint8_t>(i * 11u + 5u);

    const uint8_t aad[] = {'N', 'o', 'v', 'a', 'A', 'c', 'V', '8'};
    const uint8_t plain[] = "SpotUI NovaAc MbedTLS Hardware GCM SelfTest Payload 1234567890!";
    constexpr size_t plainLen = sizeof(plain) - 1;
    uint8_t cipher[plainLen + 16]{};
    uint8_t dec[plainLen]{};

    Gcm256Context ctx;
    if (!ctx.init(key)) return false;

    size_t cipherLen = 0;
    if (!ctx.encryptFrame(nonce, 42ULL, aad, sizeof(aad), plain, plainLen, cipher, sizeof(cipher), cipherLen)) {
        return false;
    }
    if (cipherLen != plainLen + 16) return false;

    size_t decLen = 0;
    if (!ctx.decryptFrame(nonce, 42ULL, aad, sizeof(aad), cipher, cipherLen, dec, sizeof(dec), decLen)) {
        return false;
    }
    if (decLen != plainLen || std::memcmp(plain, dec, plainLen) != 0) return false;

    // Tamper check: wrong frame index & flipped ciphertext bit must fail
    if (ctx.decryptFrame(nonce, 43ULL, aad, sizeof(aad), cipher, cipherLen, dec, sizeof(dec), decLen)) {
        return false;
    }
    cipher[0] ^= 0x01u;
    if (ctx.decryptFrame(nonce, 42ULL, aad, sizeof(aad), cipher, cipherLen, dec, sizeof(dec), decLen)) {
        return false;
    }

    StreamingSha256 sha;
    sha.update(plain, plainLen);
    std::string hex;
    if (!sha.finishHex(hex) || hex.size() != 64) return false;
    return true;
}

}  // namespace novaac
