#include "file_io.h"

#include <cerrno>
#include <cstdio>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

namespace novaac {

void ScopedFd::reset(int newFd, bool owns) {
    if (fd_ >= 0 && owns_) {
        ::close(fd_);
    }
    fd_ = newFd;
    owns_ = owns;
}

bool adviseSequential(int fd) {
    if (fd < 0) return false;
#if defined(POSIX_FADV_SEQUENTIAL)
    return ::posix_fadvise(fd, 0, 0, POSIX_FADV_SEQUENTIAL) == 0;
#else
    return true;
#endif
}

bool statFileSize(int fd, int64_t& outSize, int& outErrno) {
    struct stat st{};
    if (::fstat(fd, &st) != 0) {
        outErrno = errno;
        outSize = -1;
        return false;
    }
    if (S_ISREG(st.st_mode)) {
        outSize = static_cast<int64_t>(st.st_size);
    } else {
        outSize = -1;
    }
    outErrno = 0;
    return true;
}

bool openReadOnly(
    const std::string& path,
    ScopedFd& outFd,
    int64_t& outSize,
    NativeFailure& err,
    int trackIdx,
    const std::string& trackTitle
) {
    int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        int e = errno;
        err.code = FailureCode::SOURCE_OPEN_FAILED;
        err.trackIndex = trackIdx;
        err.trackTitle = trackTitle;
        err.stage = "OPEN_SOURCE";
        err.errNo = e;
        err.message = "Unable to open audio source file: " + path;
        return false;
    }
    ScopedFd scoped(fd, true);
    int e = 0;
    int64_t sz = -1;
    if (!statFileSize(fd, sz, e)) {
        err.code = FailureCode::SOURCE_OPEN_FAILED;
        err.trackIndex = trackIdx;
        err.trackTitle = trackTitle;
        err.stage = "STAT_SOURCE";
        err.errNo = e;
        err.message = "Unable to stat audio source file: " + path;
        return false;
    }
    if (sz <= 0) {
        err.code = FailureCode::SOURCE_EMPTY;
        err.trackIndex = trackIdx;
        err.trackTitle = trackTitle;
        err.stage = "STAT_SOURCE";
        err.message = "Audio source file is 0 bytes: " + path;
        return false;
    }
    adviseSequential(fd);
    outSize = sz;
    outFd = std::move(scoped);
    return true;
}

bool openTruncateWrite(const std::string& path, ScopedFd& outFd, NativeFailure& err) {
    int fd = ::open(path.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) {
        int e = errno;
        err.code = classifyErrno(e, false);
        err.stage = "OPEN_OUTPUT";
        err.errNo = e;
        err.message = "Unable to create archive output file: " + path;
        return false;
    }
    outFd.reset(fd, true);
    return true;
}

bool readChunk(int fd, uint8_t* dst, size_t maxBytes, size_t& outRead, int& outErrno) {
    outRead = 0;
    outErrno = 0;
    while (outRead < maxBytes) {
        ssize_t n = ::read(fd, dst + outRead, maxBytes - outRead);
        if (n > 0) {
            outRead += static_cast<size_t>(n);
        } else if (n == 0) {
            return true;  // EOF
        } else {
            if (errno == EINTR) continue;
            outErrno = errno;
            return false;
        }
    }
    return true;
}

bool readFully(int fd, uint8_t* dst, size_t exactBytes, int& outErrno) {
    size_t total = 0;
    outErrno = 0;
    while (total < exactBytes) {
        ssize_t n = ::read(fd, dst + total, exactBytes - total);
        if (n > 0) {
            total += static_cast<size_t>(n);
        } else if (n == 0) {
            outErrno = 0;
            return false;  // unexpected EOF
        } else {
            if (errno == EINTR) continue;
            outErrno = errno;
            return false;
        }
    }
    return true;
}

bool writeAll(int fd, const uint8_t* src, size_t len, int& outErrno) {
    size_t written = 0;
    outErrno = 0;
    while (written < len) {
        ssize_t n = ::write(fd, src + written, len - written);
        if (n > 0) {
            written += static_cast<size_t>(n);
        } else if (n == 0) {
            outErrno = EIO;
            return false;
        } else {
            if (errno == EINTR) continue;
            outErrno = errno;
            return false;
        }
    }
    return true;
}

bool syncData(int fd, int& outErrno) {
    outErrno = 0;
    while (::fdatasync(fd) != 0) {
        if (errno == EINTR) continue;
        // Fallback to fsync if fdatasync is unsupported on a virtual FS
        if (errno == EINVAL) {
            while (::fsync(fd) != 0) {
                if (errno == EINTR) continue;
                outErrno = errno;
                return false;
            }
            return true;
        }
        outErrno = errno;
        return false;
    }
    return true;
}

void unlinkQuietly(const std::string& path) {
    if (!path.empty()) {
        ::unlink(path.c_str());
    }
}

bool atomicRename(const std::string& fromPath, const std::string& toPath, int& outErrno) {
    if (::rename(fromPath.c_str(), toPath.c_str()) != 0) {
        outErrno = errno;
        return false;
    }
    outErrno = 0;
    return true;
}

}  // namespace novaac
