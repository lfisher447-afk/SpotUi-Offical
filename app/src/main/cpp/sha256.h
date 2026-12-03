#ifndef NOVAAC_SHA256_H
#define NOVAAC_SHA256_H

#include <cstddef>
#include <cstdint>
#include <string>

#include "mbedtls/sha256.h"

namespace novaac {

class StreamingSha256 {
public:
    StreamingSha256();
    ~StreamingSha256();

    StreamingSha256(const StreamingSha256&) = delete;
    StreamingSha256& operator=(const StreamingSha256&) = delete;

    void reset();
    bool update(const uint8_t* data, size_t len);
    bool finishHex(std::string& outHex);
    bool finishBytes(uint8_t outDigest[32]);

    static std::string toHex(const uint8_t digest[32]);

private:
    mbedtls_sha256_context ctx_;
    bool active_ = false;
};

}  // namespace novaac

#endif  // NOVAAC_SHA256_H
