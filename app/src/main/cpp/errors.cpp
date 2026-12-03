#include "errors.h"

#include <cerrno>
#include <cstring>
#include <sstream>

namespace novaac {

const char* failureCodeName(FailureCode code) {
    switch (code) {
        case FailureCode::NONE: return "NONE";
        case FailureCode::STAGING_STORAGE_INSUFFICIENT: return "STAGING_STORAGE_INSUFFICIENT";
        case FailureCode::STAGING_WRITE_FAILED: return "STAGING_WRITE_FAILED";
        case FailureCode::SOURCE_CHANGED: return "SOURCE_CHANGED";
        case FailureCode::SOURCE_OPEN_FAILED: return "SOURCE_OPEN_FAILED";
        case FailureCode::SOURCE_EMPTY: return "SOURCE_EMPTY";
        case FailureCode::DESTINATION_OPEN_FAILED: return "DESTINATION_OPEN_FAILED";
        case FailureCode::DESTINATION_WRITE_INTERRUPTED: return "DESTINATION_WRITE_INTERRUPTED";
        case FailureCode::DESTINATION_VERIFICATION_FAILED: return "DESTINATION_VERIFICATION_FAILED";
        case FailureCode::CRYPTO_ERROR: return "CRYPTO_ERROR";
        case FailureCode::AUTH_FAILED: return "AUTH_FAILED";
        case FailureCode::FORMAT_ERROR: return "FORMAT_ERROR";
        case FailureCode::MEMORY_PRESSURE: return "MEMORY_PRESSURE";
        case FailureCode::CANCELLED: return "CANCELLED";
        case FailureCode::UNKNOWN:
        default:
            return "UNKNOWN";
    }
}

FailureCode classifyErrno(int errNo, bool isDestination) {
    if (errNo == ENOSPC || errNo == EDQUOT) {
        return isDestination ? FailureCode::DESTINATION_WRITE_INTERRUPTED
                             : FailureCode::STAGING_STORAGE_INSUFFICIENT;
    }
    if (errNo == EACCES || errNo == EPERM || errNo == ENOENT || errNo == ENOTDIR) {
        return isDestination ? FailureCode::DESTINATION_OPEN_FAILED
                             : FailureCode::SOURCE_OPEN_FAILED;
    }
    if (errNo == ENOMEM) {
        return FailureCode::MEMORY_PRESSURE;
    }
    return isDestination ? FailureCode::DESTINATION_WRITE_INTERRUPTED
                         : FailureCode::STAGING_WRITE_FAILED;
}

std::string NativeFailure::format() const {
    if (ok()) return "";
    std::ostringstream oss;
    oss << "[" << failureCodeName(code) << "] ";
    if (!stage.empty()) oss << stage << ": ";
    if (trackIndex >= 0) {
        oss << "track #" << (trackIndex + 1);
        if (!trackTitle.empty()) oss << " (" << trackTitle << ")";
        oss << " ";
    }
    oss << message;
    if (byteOffset > 0) oss << " @offset=" << byteOffset;
    if (errNo != 0) oss << " (errno=" << errNo << ": " << std::strerror(errNo) << ")";
    return oss.str();
}

}  // namespace novaac
