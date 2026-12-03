#ifndef NOVAAC_ERRORS_H
#define NOVAAC_ERRORS_H

#include <cstdint>
#include <string>

namespace novaac {

enum class FailureCode : int32_t {
    NONE = 0,
    STAGING_STORAGE_INSUFFICIENT = 1,
    STAGING_WRITE_FAILED = 2,
    SOURCE_CHANGED = 3,
    SOURCE_OPEN_FAILED = 4,
    SOURCE_EMPTY = 5,
    DESTINATION_OPEN_FAILED = 6,
    DESTINATION_WRITE_INTERRUPTED = 7,
    DESTINATION_VERIFICATION_FAILED = 8,
    CRYPTO_ERROR = 9,
    AUTH_FAILED = 10,
    FORMAT_ERROR = 11,
    MEMORY_PRESSURE = 12,
    CANCELLED = 13,
    UNKNOWN = 99
};

struct NativeFailure {
    FailureCode code = FailureCode::NONE;
    int32_t trackIndex = -1;
    std::string trackTitle;
    std::string stage;
    int64_t byteOffset = 0;
    int32_t errNo = 0;
    std::string message;

    bool ok() const { return code == FailureCode::NONE; }
    std::string format() const;
};

const char* failureCodeName(FailureCode code);

FailureCode classifyErrno(int errNo, bool isDestination);

}  // namespace novaac

#endif  // NOVAAC_ERRORS_H
