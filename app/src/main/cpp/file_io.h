#ifndef NOVAAC_FILE_IO_H
#define NOVAAC_FILE_IO_H

#include <cstddef>
#include <cstdint>
#include <string>

#include "errors.h"

namespace novaac {

class ScopedFd {
public:
    ScopedFd() = default;
    explicit ScopedFd(int fd, bool owns = true) : fd_(fd), owns_(owns) {}
    ~ScopedFd() { reset(); }

    ScopedFd(const ScopedFd&) = delete;
    ScopedFd& operator=(const ScopedFd&) = delete;

    ScopedFd(ScopedFd&& other) noexcept : fd_(other.fd_), owns_(other.owns_) {
        other.fd_ = -1;
        other.owns_ = false;
    }

    ScopedFd& operator=(ScopedFd&& other) noexcept {
        if (this != &other) {
            reset();
            fd_ = other.fd_;
            owns_ = other.owns_;
            other.fd_ = -1;
            other.owns_ = false;
        }
        return *this;
    }

    int get() const { return fd_; }
    bool valid() const { return fd_ >= 0; }
    int release() {
        int f = fd_;
        fd_ = -1;
        owns_ = false;
        return f;
    }
    void reset(int newFd = -1, bool owns = true);

private:
    int fd_ = -1;
    bool owns_ = true;
};

bool openReadOnly(const std::string& path, ScopedFd& outFd, int64_t& outSize, NativeFailure& err, int trackIdx, const std::string& trackTitle);
bool openTruncateWrite(const std::string& path, ScopedFd& outFd, NativeFailure& err);
bool adviseSequential(int fd);

/** Reads exact `count` bytes or until EOF (`0` returned cleanly on EOF after reading `outRead`). Handles `EINTR`. */
bool readChunk(int fd, uint8_t* dst, size_t maxBytes, size_t& outRead, int& outErrno);
bool readFully(int fd, uint8_t* dst, size_t exactBytes, int& outErrno);
bool writeAll(int fd, const uint8_t* src, size_t len, int& outErrno);
bool syncData(int fd, int& outErrno);
void unlinkQuietly(const std::string& path);
bool atomicRename(const std::string& fromPath, const std::string& toPath, int& outErrno);
bool statFileSize(int fd, int64_t& outSize, int& outErrno);

}  // namespace novaac

#endif  // NOVAAC_FILE_IO_H
