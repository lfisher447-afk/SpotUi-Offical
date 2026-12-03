#include "sha256.h"

#include "mbedtls/platform_util.h"

namespace novaac {

StreamingSha256::StreamingSha256() {
    mbedtls_sha256_init(&ctx_);
    reset();
}

StreamingSha256::~StreamingSha256() {
    mbedtls_sha256_free(&ctx_);
}

void StreamingSha256::reset() {
    mbedtls_sha256_free(&ctx_);
    mbedtls_sha256_init(&ctx_);
    active_ = (mbedtls_sha256_starts(&ctx_, 0) == 0);
}

bool StreamingSha256::update(const uint8_t* data, size_t len) {
    if (!active_) return false;
    if (len == 0 || data == nullptr) return true;
    return mbedtls_sha256_update(&ctx_, data, len) == 0;
}

bool StreamingSha256::finishBytes(uint8_t outDigest[32]) {
    if (!active_) return false;
    int rc = mbedtls_sha256_finish(&ctx_, outDigest);
    active_ = false;
    return rc == 0;
}

bool StreamingSha256::finishHex(std::string& outHex) {
    uint8_t digest[32]{};
    bool ok = finishBytes(digest);
    if (ok) {
        outHex = toHex(digest);
    }
    mbedtls_platform_zeroize(digest, sizeof(digest));
    return ok;
}

std::string StreamingSha256::toHex(const uint8_t digest[32]) {
    static constexpr char kHex[] = "0123456789abcdef";
    std::string out(64, '0');
    for (size_t i = 0; i < 32; ++i) {
        out[i * 2] = kHex[(digest[i] >> 4) & 0x0F];
        out[i * 2 + 1] = kHex[digest[i] & 0x0F];
    }
    return out;
}

}  // namespace novaac
