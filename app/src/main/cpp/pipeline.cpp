#include "pipeline.h"

#include <algorithm>
#include <chrono>
#include <condition_variable>
#include <cstdio>
#include <cstring>
#include <deque>
#include <map>
#include <mutex>
#include <thread>
#include <zlib.h>

#include "crypto_gcm.h"
#include "file_io.h"
#include "mbedtls/platform_util.h"
#include "sha256.h"

namespace novaac {

namespace {

constexpr char kMagic[] = "NOVAAC5";
constexpr size_t kMagicLen = 7;

constexpr uint8_t OP_META_NAME = 0x01;
constexpr uint8_t OP_META_SOURCE = 0x02;
constexpr uint8_t OP_META_TIMESTAMP = 0x03;
constexpr uint8_t OP_TRACK_BEGIN = 0x10;
constexpr uint8_t OP_TRACK_STABLE_ID = 0x11;
constexpr uint8_t OP_TRACK_TITLE = 0x12;
constexpr uint8_t OP_TRACK_ARTIST = 0x13;
constexpr uint8_t OP_TRACK_ALBUM = 0x14;
constexpr uint8_t OP_TRACK_ARTWORK = 0x15;
constexpr uint8_t OP_TRACK_DURATION = 0x16;
constexpr uint8_t OP_TRACK_EXPLICIT = 0x17;
constexpr uint8_t OP_TRACK_ARTIST_IDS = 0x18;
constexpr uint8_t OP_AUDIO_PAYLOAD = 0x20;
constexpr uint8_t OP_AUDIO_CONTAINER = 0x21;
constexpr uint8_t OP_AUDIO_FILE_NAME = 0x22;
constexpr uint8_t OP_AUDIO_SHA256 = 0x23;
constexpr uint8_t OP_AUDIO_TRAILER = 0x24;
constexpr uint8_t OP_TRACK_END = 0x1F;
constexpr uint8_t OP_ARCHIVE_END = 0xFF;

constexpr uint64_t kProgressThrottleMs = 120;

uint64_t nowMs() {
    using namespace std::chrono;
    return static_cast<uint64_t>(duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count());
}

void waitWhilePaused(PipelineControl& ctrl) {
    while (ctrl.isPaused() && !ctrl.isCancelled()) {
        std::this_thread::sleep_for(std::chrono::milliseconds(25));
    }
}

std::string toModifiedUtf8(const std::string& utf8, size_t maxBytes = 65535u) {
    std::string out;
    out.reserve(std::min(utf8.size() + 8u, maxBytes));
    size_t i = 0;
    const size_t n = utf8.size();
    while (i < n) {
        uint8_t b0 = static_cast<uint8_t>(utf8[i]);
        if (b0 >= 0x01u && b0 <= 0x7Fu) {
            if (out.size() + 1u > maxBytes) break;
            out.push_back(static_cast<char>(b0));
            i += 1;
        } else if (b0 == 0x00u) {
            if (out.size() + 2u > maxBytes) break;
            out.push_back(static_cast<char>(0xC0u));
            out.push_back(static_cast<char>(0x80u));
            i += 1;
        } else if ((b0 & 0xE0u) == 0xC0u && i + 1 < n) {
            if (out.size() + 2u > maxBytes) break;
            out.push_back(utf8[i]);
            out.push_back(utf8[i + 1]);
            i += 2;
        } else if ((b0 & 0xF0u) == 0xE0u && i + 2 < n) {
            if (out.size() + 3u > maxBytes) break;
            out.push_back(utf8[i]);
            out.push_back(utf8[i + 1]);
            out.push_back(utf8[i + 2]);
            i += 3;
        } else if ((b0 & 0xF8u) == 0xF0u && i + 3 < n) {
            uint32_t cp = ((static_cast<uint32_t>(b0) & 0x07u) << 18) |
                          ((static_cast<uint32_t>(static_cast<uint8_t>(utf8[i + 1])) & 0x3Fu) << 12) |
                          ((static_cast<uint32_t>(static_cast<uint8_t>(utf8[i + 2])) & 0x3Fu) << 6) |
                          (static_cast<uint32_t>(static_cast<uint8_t>(utf8[i + 3])) & 0x3Fu);
            if (cp > 0xFFFFu) {
                if (out.size() + 6u > maxBytes) break;
                cp -= 0x10000u;
                uint16_t hi = static_cast<uint16_t>(0xD800u + (cp >> 10));
                uint16_t lo = static_cast<uint16_t>(0xDC00u + (cp & 0x3FFu));
                auto append3 = [&out](uint16_t ch) {
                    out.push_back(static_cast<char>(0xE0u | ((ch >> 12) & 0x0Fu)));
                    out.push_back(static_cast<char>(0x80u | ((ch >> 6) & 0x3Fu)));
                    out.push_back(static_cast<char>(0x80u | (ch & 0x3Fu)));
                };
                append3(hi);
                append3(lo);
            } else {
                if (out.size() + 3u > maxBytes) break;
                out.push_back(static_cast<char>(0xE0u | ((cp >> 12) & 0x0Fu)));
                out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
                out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
            }
            i += 4;
        } else {
            if (out.size() + 1u > maxBytes) break;
            out.push_back('?');
            i += 1;
        }
    }
    return out;
}

std::string fromModifiedUtf8(const uint8_t* data, size_t len) {
    std::string out;
    out.reserve(len);
    size_t i = 0;
    while (i < len) {
        uint8_t b0 = data[i];
        if ((b0 & 0x80u) == 0u) {
            out.push_back(static_cast<char>(b0));
            i += 1;
        } else if ((b0 & 0xE0u) == 0xC0u && i + 1 < len) {
            if (b0 == 0xC0u && data[i + 1] == 0x80u) {
                out.push_back('\0');
            } else {
                out.push_back(static_cast<char>(b0));
                out.push_back(static_cast<char>(data[i + 1]));
            }
            i += 2;
        } else if ((b0 & 0xF0u) == 0xE0u && i + 2 < len) {
            uint16_t u1 = static_cast<uint16_t>(((b0 & 0x0Fu) << 12) | ((data[i + 1] & 0x3Fu) << 6) | (data[i + 2] & 0x3Fu));
            if (u1 >= 0xD800u && u1 <= 0xDBFFu && i + 5 < len && (data[i + 3] & 0xF0u) == 0xE0u) {
                uint16_t u2 = static_cast<uint16_t>(((data[i + 3] & 0x0Fu) << 12) | ((data[i + 4] & 0x3Fu) << 6) | (data[i + 5] & 0x3Fu));
                if (u2 >= 0xDC00u && u2 <= 0xDFFFu) {
                    uint32_t cp = 0x10000u + ((static_cast<uint32_t>(u1 - 0xD800u) << 10) | static_cast<uint32_t>(u2 - 0xDC00u));
                    out.push_back(static_cast<char>(0xF0u | ((cp >> 18) & 0x07u)));
                    out.push_back(static_cast<char>(0x80u | ((cp >> 12) & 0x3Fu)));
                    out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
                    out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
                    i += 6;
                    continue;
                }
            }
            out.push_back(static_cast<char>(data[i]));
            out.push_back(static_cast<char>(data[i + 1]));
            out.push_back(static_cast<char>(data[i + 2]));
            i += 3;
        } else {
            out.push_back(static_cast<char>(b0));
            i += 1;
        }
    }
    return out;
}

std::string safeAudioExtension(const std::string& raw) {
    std::string lower;
    lower.reserve(raw.size());
    for (char c : raw) {
        char lc = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
        if (lc == '.' && lower.empty()) continue;
        lower.push_back(lc);
    }
    if (lower == "m4a" || lower == "mp4" || lower == "webm" || lower == "opus" ||
        lower == "ogg" || lower == "flac" || lower == "mp3" || lower == "wav" || lower == "aac") {
        return lower;
    }
    return "m4a";
}

// ============================================================================
// Framed AEAD Pipeline Sink + GZIP Compressor (StoredBlock or Fast Zlib)
// ============================================================================

struct PlainFrameJob {
    uint64_t index = 0;
    NativeBufferPool::ScopedBuffer plainBuf;
    size_t plainLen = 0;
};

struct CipherFrameJob {
    uint64_t index = 0;
    NativeBufferPool::ScopedBuffer cipherBuf;
    size_t plainLen = 0;
    size_t cipherLen = 0;
};

class FramedEncryptCoordinator {
public:
    FramedEncryptCoordinator(
        int outFd,
        StreamingSha256* archiveSha,
        const uint8_t key[32],
        const uint8_t baseNonce[12],
        const std::vector<uint8_t>& aadHeader,
        uint32_t frameBytes,
        uint32_t workerCount,
        PipelineControl& control
    )
        : outFd_(outFd),
          archiveSha_(archiveSha),
          aadHeader_(aadHeader),
          control_(control),
          plainPool_(std::clamp<size_t>(workerCount + 2u, NativeBufferPool::kMinBlocks, NativeBufferPool::kMaxBlocks), frameBytes),
          cipherPool_(std::clamp<size_t>(workerCount + 2u, NativeBufferPool::kMinBlocks, NativeBufferPool::kMaxBlocks), frameBytes + Gcm256Context::kTagBytes + 64u) {
        std::memcpy(key_, key, 32);
        std::memcpy(baseNonce_, baseNonce, 12);
        frameCapacity_ = plainPool_.blockCapacity();
        workers_ = std::clamp<uint32_t>(workerCount, 1u, 4u);
    }

    ~FramedEncryptCoordinator() {
        stopWorkers();
        mbedtls_platform_zeroize(key_, sizeof(key_));
        mbedtls_platform_zeroize(baseNonce_, sizeof(baseNonce_));
    }

    bool start() {
        if (!plainPool_.initialized() || !cipherPool_.initialized()) {
            setFailure(FailureCode::MEMORY_PRESSURE, "START_NATIVE_POOL", "Unable to allocate aligned native buffer pools");
            return false;
        }
        currentPlain_ = acquirePlain();
        if (!currentPlain_.valid()) {
            setFailure(FailureCode::CANCELLED, "ACQUIRE_PLAIN", "Export cancelled while initializing buffer");
            return false;
        }

        writerThread_ = std::thread(&FramedEncryptCoordinator::writerLoop, this);
        encryptThreads_.reserve(workers_);
        for (uint32_t i = 0; i < workers_; ++i) {
            encryptThreads_.emplace_back(&FramedEncryptCoordinator::workerLoop, this);
        }
        return true;
    }

    bool writePlaintext(const uint8_t* data, size_t len) {
        if (hasError() || control_.isCancelled()) return false;
        size_t offset = 0;
        while (offset < len) {
            waitWhilePaused(control_);
            if (hasError()) return false;
            if (control_.isCancelled()) {
                setFailure(FailureCode::CANCELLED, "ENCRYPT_STREAM", "NovaAc export cancelled");
                return false;
            }
            if (!currentPlain_.valid()) {
                currentPlain_ = acquirePlain();
                if (!currentPlain_.valid()) {
                    if (control_.isCancelled()) {
                        setFailure(FailureCode::CANCELLED, "ACQUIRE_PLAIN", "NovaAc export cancelled");
                    }
                    return false;
                }
            }
            size_t avail = frameCapacity_ - currentOffset_;
            size_t toCopy = std::min(avail, len - offset);
            std::memcpy(currentPlain_.data() + currentOffset_, data + offset, toCopy);
            currentOffset_ += toCopy;
            offset += toCopy;
            if (currentOffset_ == frameCapacity_) {
                if (!submitCurrentFrame()) return false;
            }
        }
        return true;
    }

    bool finish(bool writeTerminator) {
        if (finished_) return !hasError();
        finished_ = true;

        bool ok = true;
        if (!hasError() && currentOffset_ > 0) {
            ok = submitCurrentFrame();
        } else {
            currentPlain_.release();
            currentOffset_ = 0;
        }

        {
            std::lock_guard<std::mutex> lock(pendingMutex_);
            producerDone_ = true;
        }
        pendingCv_.notify_all();

        for (auto& t : encryptThreads_) {
            if (t.joinable()) t.join();
        }
        encryptThreads_.clear();

        {
            std::lock_guard<std::mutex> lock(writeMutex_);
            workersDone_ = true;
        }
        writeCv_.notify_all();

        if (writerThread_.joinable()) writerThread_.join();

        if (hasError()) return false;
        if (control_.isCancelled()) {
            setFailure(FailureCode::CANCELLED, "FINALIZE_FRAMES", "NovaAc export cancelled");
            return false;
        }
        if (writeTerminator && ok) {
            uint8_t term[16]{};
            Gcm256Context::writeBigEndian64(term, static_cast<uint64_t>(-1LL));
            Gcm256Context::writeBigEndian32(term + 8, 0u);
            Gcm256Context::writeBigEndian32(term + 12, 0u);
            int e = 0;
            if (!writeAll(outFd_, term, sizeof(term), e)) {
                setFailure(classifyErrno(e, !isStaging_), "WRITE_TERMINATOR", "Failed writing framed EOF terminator", e);
                return false;
            }
            if (archiveSha_ != nullptr) {
                archiveSha_->update(term, sizeof(term));
            }
            rawBytesWritten_.fetch_add(sizeof(term), std::memory_order_relaxed);
        }
        return ok && !hasError();
    }

    void stopWorkers() {
        plainPool_.shutdown();
        cipherPool_.shutdown();
        {
            std::lock_guard<std::mutex> lock(pendingMutex_);
            producerDone_ = true;
        }
        pendingCv_.notify_all();
        for (auto& t : encryptThreads_) {
            if (t.joinable()) t.join();
        }
        encryptThreads_.clear();
        {
            std::lock_guard<std::mutex> lock(writeMutex_);
            workersDone_ = true;
        }
        writeCv_.notify_all();
        if (writerThread_.joinable()) writerThread_.join();
    }

    void setIsStaging(bool staging) { isStaging_ = staging; }
    int64_t rawBytesWritten() const { return rawBytesWritten_.load(std::memory_order_relaxed); }
    uint64_t framesWritten() const { return framesWritten_.load(std::memory_order_relaxed); }

    bool hasError() const { return errorFlag_.load(std::memory_order_acquire); }
    NativeFailure failure() const {
        std::lock_guard<std::mutex> lock(errMutex_);
        return failure_;
    }

    PoolStatsSnapshot mergedPoolStats() const {
        PoolStatsSnapshot p = plainPool_.stats();
        PoolStatsSnapshot c = cipherPool_.stats();
        PoolStatsSnapshot merged{};
        merged.totalBlocks = p.totalBlocks + c.totalBlocks;
        merged.blockCapacityBytes = p.blockCapacityBytes;
        merged.inUse = p.inUse + c.inUse;
        merged.highWaterMark = p.highWaterMark + c.highWaterMark;
        merged.bytesAllocated = p.bytesAllocated + c.bytesAllocated;
        merged.waitsCount = p.waitsCount + c.waitsCount;
        merged.acquireCount = p.acquireCount + c.acquireCount;
        merged.releaseCount = p.releaseCount + c.releaseCount;
        return merged;
    }

private:
    NativeBufferPool::ScopedBuffer acquirePlain() {
        return plainPool_.acquire([this]() {
            return hasError() || control_.isCancelled();
        });
    }

    bool submitCurrentFrame() {
        size_t plainLen = currentOffset_;
        if (plainLen == 0) return true;
        currentOffset_ = 0;

        PlainFrameJob job;
        job.index = nextSubmitIdx_++;
        job.plainLen = plainLen;
        job.plainBuf = std::move(currentPlain_);

        {
            std::lock_guard<std::mutex> lock(pendingMutex_);
            pendingQueue_.push_back(std::move(job));
        }
        pendingCv_.notify_one();
        return true;
    }

    void workerLoop() {
        Gcm256Context gcm;
        if (!gcm.init(key_)) {
            setFailure(FailureCode::CRYPTO_ERROR, "INIT_AES_GCM", "Failed to initialize Mbed TLS AES-256-GCM worker");
            plainPool_.shutdown();
            cipherPool_.shutdown();
            return;
        }

        while (true) {
            PlainFrameJob job;
            {
                std::unique_lock<std::mutex> lock(pendingMutex_);
                pendingCv_.wait(lock, [this]() {
                    return !pendingQueue_.empty() || producerDone_ || hasError() || control_.isCancelled();
                });
                if (hasError() || control_.isCancelled()) break;
                if (pendingQueue_.empty()) {
                    if (producerDone_) break;
                    continue;
                }
                job = std::move(pendingQueue_.front());
                pendingQueue_.pop_front();
            }

            waitWhilePaused(control_);
            if (control_.isCancelled()) {
                setFailure(FailureCode::CANCELLED, "ENCRYPT_WORKER", "NovaAc export cancelled");
                plainPool_.shutdown();
                cipherPool_.shutdown();
                break;
            }

            NativeBufferPool::ScopedBuffer cipherBuf = cipherPool_.acquire([this]() {
                return hasError() || control_.isCancelled();
            });
            if (!cipherBuf.valid()) {
                if (control_.isCancelled()) {
                    setFailure(FailureCode::CANCELLED, "ACQUIRE_CIPHER", "NovaAc export cancelled");
                }
                break;
            }

            size_t cipherLen = 0;
            bool ok = gcm.encryptFrame(
                baseNonce_,
                job.index,
                aadHeader_.empty() ? nullptr : aadHeader_.data(),
                aadHeader_.size(),
                job.plainBuf.data(),
                job.plainLen,
                cipherBuf.data(),
                cipherBuf.capacity(),
                cipherLen
            );
            // Release plaintext block immediately back to pool (zeroized inside release!)
            job.plainBuf.release();

            if (!ok) {
                cipherBuf.release();
                setFailure(FailureCode::CRYPTO_ERROR, "ENCRYPT_FRAME", "AES-256-GCM encryption failed at frame " + std::to_string(job.index));
                plainPool_.shutdown();
                cipherPool_.shutdown();
                break;
            }

            CipherFrameJob outJob;
            outJob.index = job.index;
            outJob.plainLen = job.plainLen;
            outJob.cipherLen = cipherLen;
            outJob.cipherBuf = std::move(cipherBuf);

            {
                std::lock_guard<std::mutex> lock(writeMutex_);
                reorderMap_.emplace(outJob.index, std::move(outJob));
            }
            writeCv_.notify_one();
        }
    }

    void writerLoop() {
        uint64_t nextWriteIdx = 0;
        while (true) {
            CipherFrameJob job;
            {
                std::unique_lock<std::mutex> lock(writeMutex_);
                writeCv_.wait(lock, [this, nextWriteIdx]() {
                    return reorderMap_.find(nextWriteIdx) != reorderMap_.end() ||
                           workersDone_ || hasError() || control_.isCancelled();
                });
                if (hasError() || control_.isCancelled()) {
                    reorderMap_.clear();
                    break;
                }
                auto it = reorderMap_.find(nextWriteIdx);
                if (it == reorderMap_.end()) {
                    if (workersDone_) {
                        if (!reorderMap_.empty()) {
                            setFailure(FailureCode::UNKNOWN, "WRITER_ORDER", "Frame sequence gap at frame " + std::to_string(nextWriteIdx));
                        }
                        break;
                    }
                    continue;
                }
                job = std::move(it->second);
                reorderMap_.erase(it);
            }

            uint8_t frameHdr[16];
            Gcm256Context::writeBigEndian64(frameHdr, job.index);
            Gcm256Context::writeBigEndian32(frameHdr + 8, static_cast<uint32_t>(job.plainLen));
            Gcm256Context::writeBigEndian32(frameHdr + 12, static_cast<uint32_t>(job.cipherLen));

            int e = 0;
            if (!writeAll(outFd_, frameHdr, sizeof(frameHdr), e) ||
                !writeAll(outFd_, job.cipherBuf.data(), job.cipherLen, e)) {
                setFailure(
                    classifyErrno(e, !isStaging_),
                    "WRITE_FRAME",
                    "Failed writing encrypted frame #" + std::to_string(job.index),
                    e
                );
                job.cipherBuf.release();
                plainPool_.shutdown();
                cipherPool_.shutdown();
                pendingCv_.notify_all();
                break;
            }
            if (archiveSha_ != nullptr) {
                archiveSha_->update(frameHdr, sizeof(frameHdr));
                archiveSha_->update(job.cipherBuf.data(), job.cipherLen);
            }
            job.cipherBuf.release();

            rawBytesWritten_.fetch_add(16LL + static_cast<int64_t>(job.cipherLen), std::memory_order_relaxed);
            framesWritten_.fetch_add(1ULL, std::memory_order_relaxed);
            ++nextWriteIdx;
        }
    }

    void setFailure(FailureCode code, const std::string& stage, const std::string& msg, int errNo = 0) {
        std::lock_guard<std::mutex> lock(errMutex_);
        if (failure_.ok()) {
            failure_.code = code;
            failure_.stage = stage;
            failure_.errNo = errNo;
            failure_.message = msg;
            errorFlag_.store(true, std::memory_order_release);
        }
    }

    int outFd_;
    StreamingSha256* archiveSha_;
    std::vector<uint8_t> aadHeader_;
    PipelineControl& control_;
    bool isStaging_ = true;

    uint8_t key_[32]{};
    uint8_t baseNonce_[12]{};
    NativeBufferPool plainPool_;
    NativeBufferPool cipherPool_;
    size_t frameCapacity_ = 0;
    uint32_t workers_ = 2;

    NativeBufferPool::ScopedBuffer currentPlain_;
    size_t currentOffset_ = 0;
    uint64_t nextSubmitIdx_ = 0;
    bool finished_ = false;

    std::mutex pendingMutex_;
    std::condition_variable pendingCv_;
    std::deque<PlainFrameJob> pendingQueue_;
    bool producerDone_ = false;

    std::mutex writeMutex_;
    std::condition_variable writeCv_;
    std::map<uint64_t, CipherFrameJob> reorderMap_;
    bool workersDone_ = false;

    std::vector<std::thread> encryptThreads_;
    std::thread writerThread_;

    std::atomic<int64_t> rawBytesWritten_{0};
    std::atomic<uint64_t> framesWritten_{0};
    std::atomic<bool> errorFlag_{false};
    mutable std::mutex errMutex_;
    NativeFailure failure_{};
};

// Emits RFC 1952 GZIP either using zero-deflate Stored-Block (BTYPE=00, max 65,535 B/block)
// or zlib deflateInit2 (level 1). Never allocates unbounded memory.
class StreamingGzipEncoder {
public:
    StreamingGzipEncoder(FramedEncryptCoordinator& sink, bool zeroDeflate)
        : sink_(sink), zeroDeflate_(zeroDeflate) {
        pendingBlock_.resize(kMaxStoredBlock);
        outScratch_.resize(128u * 1024u);
    }

    ~StreamingGzipEncoder() {
        if (zlibInit_) {
            deflateEnd(&zstream_);
            zlibInit_ = false;
        }
    }

    bool start() {
        if (zeroDeflate_) {
            static constexpr uint8_t kGzipHeader[10] = {
                0x1fu, 0x8bu, 0x08u, 0x00u, 0x00u, 0x00u, 0x00u, 0x00u, 0x00u, 0x03u
            };
            crc_ = crc32(0L, Z_NULL, 0);
            inputSize_ = 0;
            pendingLen_ = 0;
            started_ = true;
            return sink_.writePlaintext(kGzipHeader, sizeof(kGzipHeader));
        } else {
            std::memset(&zstream_, 0, sizeof(zstream_));
            int rc = deflateInit2(&zstream_, Z_BEST_SPEED, Z_DEFLATED, 16 + MAX_WBITS, 8, Z_DEFAULT_STRATEGY);
            if (rc != Z_OK) return false;
            zlibInit_ = true;
            started_ = true;
            return true;
        }
    }

    bool write(const uint8_t* data, size_t len) {
        if (len == 0) return true;
        if (!started_ && !start()) return false;

        if (zeroDeflate_) {
            size_t offset = 0;
            while (offset < len) {
                size_t space = kMaxStoredBlock - pendingLen_;
                size_t toCopy = std::min(space, len - offset);
                std::memcpy(pendingBlock_.data() + pendingLen_, data + offset, toCopy);
                pendingLen_ += toCopy;
                offset += toCopy;
                if (pendingLen_ == kMaxStoredBlock) {
                    if (!emitStoredBlock(false)) return false;
                }
            }
            return true;
        } else {
            zstream_.next_in = const_cast<Bytef*>(reinterpret_cast<const Bytef*>(data));
            zstream_.avail_in = static_cast<uInt>(len);
            while (zstream_.avail_in > 0) {
                zstream_.next_out = reinterpret_cast<Bytef*>(outScratch_.data());
                zstream_.avail_out = static_cast<uInt>(outScratch_.size());
                int rc = deflate(&zstream_, Z_NO_FLUSH);
                if (rc == Z_STREAM_ERROR) return false;
                size_t have = outScratch_.size() - zstream_.avail_out;
                if (have > 0 && !sink_.writePlaintext(outScratch_.data(), have)) return false;
            }
            return true;
        }
    }

    bool writeByte(uint8_t b) { return write(&b, 1); }

    bool writeInt32BE(int32_t v) {
        uint8_t buf[4];
        Gcm256Context::writeBigEndian32(buf, static_cast<uint32_t>(v));
        return write(buf, 4);
    }

    bool writeInt64BE(int64_t v) {
        uint8_t buf[8];
        Gcm256Context::writeBigEndian64(buf, static_cast<uint64_t>(v));
        return write(buf, 8);
    }

    bool writeVarInt(int32_t value) {
        uint32_t v = static_cast<uint32_t>(value);
        uint8_t buf[5];
        size_t n = 0;
        while ((v & ~0x7Fu) != 0u) {
            buf[n++] = static_cast<uint8_t>((v & 0x7Fu) | 0x80u);
            v >>= 7;
        }
        buf[n++] = static_cast<uint8_t>(v & 0x7Fu);
        return write(buf, n);
    }

    bool writeVarLong(uint64_t value) {
        uint64_t v = value;
        uint8_t buf[10];
        size_t n = 0;
        while ((v & ~0x7FULL) != 0ULL) {
            buf[n++] = static_cast<uint8_t>((v & 0x7FULL) | 0x80ULL);
            v >>= 7;
        }
        buf[n++] = static_cast<uint8_t>(v & 0x7FULL);
        return write(buf, n);
    }

    bool writeUTF(const std::string& utf8) {
        std::string mod = toModifiedUtf8(utf8, 65535u);
        uint16_t len = static_cast<uint16_t>(mod.size());
        uint8_t hdr[2] = {
            static_cast<uint8_t>((len >> 8) & 0xFFu),
            static_cast<uint8_t>(len & 0xFFu)
        };
        if (!write(hdr, 2)) return false;
        if (len == 0) return true;
        return write(reinterpret_cast<const uint8_t*>(mod.data()), len);
    }

    bool finish() {
        if (!started_) return true;
        if (zeroDeflate_) {
            if (!emitStoredBlock(true)) return false;
            uint8_t trailer[8];
            writeLE32(trailer, static_cast<uint32_t>(crc_));
            writeLE32(trailer + 4, static_cast<uint32_t>(inputSize_ & 0xFFFFFFFFULL));
            return sink_.writePlaintext(trailer, sizeof(trailer));
        } else {
            zstream_.next_in = nullptr;
            zstream_.avail_in = 0;
            while (true) {
                zstream_.next_out = reinterpret_cast<Bytef*>(outScratch_.data());
                zstream_.avail_out = static_cast<uInt>(outScratch_.size());
                int rc = deflate(&zstream_, Z_FINISH);
                if (rc == Z_STREAM_ERROR) return false;
                size_t have = outScratch_.size() - zstream_.avail_out;
                if (have > 0 && !sink_.writePlaintext(outScratch_.data(), have)) return false;
                if (rc == Z_STREAM_END) break;
            }
            deflateEnd(&zstream_);
            zlibInit_ = false;
            return true;
        }
    }

private:
    static constexpr size_t kMaxStoredBlock = 65535u;

    static void writeLE32(uint8_t* dst, uint32_t v) {
        dst[0] = static_cast<uint8_t>(v & 0xFFu);
        dst[1] = static_cast<uint8_t>((v >> 8) & 0xFFu);
        dst[2] = static_cast<uint8_t>((v >> 16) & 0xFFu);
        dst[3] = static_cast<uint8_t>((v >> 24) & 0xFFu);
    }

    bool emitStoredBlock(bool finalBlock) {
        uint16_t len = static_cast<uint16_t>(pendingLen_);
        uint16_t nlen = static_cast<uint16_t>(len ^ 0xFFFFu);
        uint8_t hdr[5] = {
            static_cast<uint8_t>(finalBlock ? 0x01u : 0x00u),
            static_cast<uint8_t>(len & 0xFFu),
            static_cast<uint8_t>((len >> 8) & 0xFFu),
            static_cast<uint8_t>(nlen & 0xFFu),
            static_cast<uint8_t>((nlen >> 8) & 0xFFu),
        };
        if (!sink_.writePlaintext(hdr, sizeof(hdr))) return false;
        if (len > 0) {
            crc_ = crc32(crc_, pendingBlock_.data(), static_cast<uInt>(len));
            inputSize_ += len;
            if (!sink_.writePlaintext(pendingBlock_.data(), len)) return false;
        }
        pendingLen_ = 0;
        return true;
    }

    FramedEncryptCoordinator& sink_;
    bool zeroDeflate_;
    bool started_ = false;
    bool zlibInit_ = false;
    z_stream zstream_{};
    uLong crc_ = 0;
    uint64_t inputSize_ = 0;
    size_t pendingLen_ = 0;
    std::vector<uint8_t> pendingBlock_;
    std::vector<uint8_t> outScratch_;
};

// Bounded read buffer helper for track streaming overlapped with packer
struct RawAudioChunk {
    NativeBufferPool::ScopedBuffer buf;
    size_t len = 0;
    bool eof = false;
};

// ============================================================================
// Framed Decrypt Coordinator (Parallel Mbed TLS AES-256-GCM Verify & Stream)
// ============================================================================

struct DecryptInputFrame {
    uint64_t index = 0;
    uint32_t expectedPlainLen = 0;
    uint32_t cipherLen = 0;
    NativeBufferPool::ScopedBuffer cipherBuf;
};

struct DecryptedOutFrame {
    uint64_t index = 0;
    size_t plainLen = 0;
    NativeBufferPool::ScopedBuffer plainBuf;
};

class FramedDecryptStream {
public:
    FramedDecryptStream(
        int inFd,
        StreamingSha256* archiveSha,
        const uint8_t key[32],
        const uint8_t baseNonce[12],
        const std::vector<uint8_t>& aadHeader,
        uint32_t maxFrameBytes,
        uint32_t workerCount,
        PipelineControl& control
    )
        : inFd_(inFd),
          archiveSha_(archiveSha),
          aadHeader_(aadHeader),
          maxFrameBytes_(std::clamp<uint32_t>(maxFrameBytes, 64u * 1024u, 4u * 1024u * 1024u)),
          control_(control),
          // For standard <= 1 MiB frames use 4..6 blocks; for legacy 4 MiB frames use 3+3 blocks (<= 24 MiB)
          cipherPool_(
              maxFrameBytes_ <= NativeBufferPool::kMaxBlockBytes
                  ? std::clamp<size_t>(workerCount + 2u, 4u, 6u)
                  : 3u,
              std::max<size_t>(maxFrameBytes_ + 64u, NativeBufferPool::kMinBlockBytes)
          ),
          plainPool_(
              maxFrameBytes_ <= NativeBufferPool::kMaxBlockBytes
                  ? std::clamp<size_t>(workerCount + 2u, 4u, 6u)
                  : 3u,
              std::max<size_t>(maxFrameBytes_, NativeBufferPool::kMinBlockBytes)
          ) {
        std::memcpy(key_, key, 32);
        std::memcpy(baseNonce_, baseNonce, 12);
        workers_ = (maxFrameBytes_ <= NativeBufferPool::kMaxBlockBytes)
                       ? std::clamp<uint32_t>(workerCount, 1u, 4u)
                       : std::clamp<uint32_t>(workerCount, 1u, 2u);
    }

    ~FramedDecryptStream() {
        stop();
        mbedtls_platform_zeroize(key_, sizeof(key_));
        mbedtls_platform_zeroize(baseNonce_, sizeof(baseNonce_));
    }

    bool start() {
        if (!cipherPool_.initialized() || !plainPool_.initialized()) {
            setFailure(FailureCode::MEMORY_PRESSURE, "INIT_DECRYPT_POOL", "Unable to initialize decrypt native buffer pool");
            return false;
        }
        readerThread_ = std::thread(&FramedDecryptStream::readerLoop, this);
        workerThreads_.reserve(workers_);
        for (uint32_t i = 0; i < workers_; ++i) {
            workerThreads_.emplace_back(&FramedDecryptStream::workerLoop, this);
        }
        return true;
    }

    /** Pulls sequential decrypted plaintext bytes. Returns >0 on data, 0 on EOF, -1 on error/cancel. */
    ssize_t read(uint8_t* dst, size_t maxBytes) {
        if (hasError() || control_.isCancelled()) return -1;
        size_t totalCopied = 0;
        while (totalCopied < maxBytes) {
            if (curOffset_ >= curLen_) {
                curFrame_.release();
                curOffset_ = 0;
                curLen_ = 0;

                std::unique_lock<std::mutex> lock(readyMutex_);
                readyCv_.wait(lock, [this]() {
                    return readyMap_.find(nextConsumeIdx_) != readyMap_.end() ||
                           workersDone_ || hasError() || control_.isCancelled();
                });
                if (hasError()) return -1;
                if (control_.isCancelled()) {
                    setFailure(FailureCode::CANCELLED, "DECRYPT_READ", "Cancelled");
                    return -1;
                }
                auto it = readyMap_.find(nextConsumeIdx_);
                if (it == readyMap_.end()) {
                    if (workersDone_) {
                        if (!readyMap_.empty()) {
                            setFailure(FailureCode::FORMAT_ERROR, "DECRYPT_SEQ", "Missing decrypted frame in sequence");
                            return -1;
                        }
                        if (nextConsumeIdx_ == 0) {
                            setFailure(FailureCode::FORMAT_ERROR, "DECRYPT_EMPTY", "Framed archive contained no encrypted body frames");
                            return -1;
                        }
                        break;  // Clean EOF
                    }
                    continue;
                }
                DecryptedOutFrame next = std::move(it->second);
                readyMap_.erase(it);
                ++nextConsumeIdx_;
                curFrame_ = std::move(next.plainBuf);
                curLen_ = next.plainLen;
                curOffset_ = 0;
                totalPlaintextBytes_.fetch_add(curLen_, std::memory_order_relaxed);
            }
            size_t avail = curLen_ - curOffset_;
            size_t n = std::min(avail, maxBytes - totalCopied);
            std::memcpy(dst + totalCopied, curFrame_.data() + curOffset_, n);
            curOffset_ += n;
            totalCopied += n;
        }
        return static_cast<ssize_t>(totalCopied);
    }

    void stop() {
        curFrame_.release();
        cipherPool_.shutdown();
        plainPool_.shutdown();
        if (readerThread_.joinable()) readerThread_.join();
        {
            std::lock_guard<std::mutex> lock(inMutex_);
            readerDone_ = true;
        }
        inCv_.notify_all();
        for (auto& t : workerThreads_) {
            if (t.joinable()) t.join();
        }
        workerThreads_.clear();
        {
            std::lock_guard<std::mutex> lock(readyMutex_);
            readyMap_.clear();
            workersDone_ = true;
        }
        readyCv_.notify_all();
    }

    bool hasError() const { return errorFlag_.load(std::memory_order_acquire); }
    NativeFailure failure() const {
        std::lock_guard<std::mutex> lock(errMutex_);
        return failure_;
    }

    uint64_t totalFrames() const { return totalFrames_.load(std::memory_order_relaxed); }
    uint64_t totalPlaintextBytes() const { return totalPlaintextBytes_.load(std::memory_order_relaxed); }
    uint64_t totalCiphertextBytes() const { return totalCiphertextBytes_.load(std::memory_order_relaxed); }

    PoolStatsSnapshot mergedPoolStats() const {
        PoolStatsSnapshot c = cipherPool_.stats();
        PoolStatsSnapshot p = plainPool_.stats();
        PoolStatsSnapshot m{};
        m.totalBlocks = c.totalBlocks + p.totalBlocks;
        m.blockCapacityBytes = p.blockCapacityBytes;
        m.inUse = c.inUse + p.inUse;
        m.highWaterMark = c.highWaterMark + p.highWaterMark;
        m.bytesAllocated = c.bytesAllocated + p.bytesAllocated;
        m.waitsCount = c.waitsCount + p.waitsCount;
        m.acquireCount = c.acquireCount + p.acquireCount;
        m.releaseCount = c.releaseCount + p.releaseCount;
        return m;
    }

private:
    void readerLoop() {
        uint64_t expectedIdx = 0;
        while (!hasError() && !control_.isCancelled()) {
            uint8_t hdr[16];
            int e = 0;
            if (!readFully(inFd_, hdr, sizeof(hdr), e)) {
                setFailure(FailureCode::FORMAT_ERROR, "READ_FRAME_HDR", "Unexpected EOF reading frame header", e);
                break;
            }
            if (archiveSha_ != nullptr) {
                archiveSha_->update(hdr, sizeof(hdr));
            }
            int64_t frameIndexSigned = static_cast<int64_t>(Gcm256Context::readBigEndian64(hdr));
            int32_t plainLenSigned = static_cast<int32_t>(Gcm256Context::readBigEndian32(hdr + 8));
            int32_t cipherLenSigned = static_cast<int32_t>(Gcm256Context::readBigEndian32(hdr + 12));

            if (frameIndexSigned == -1LL) {
                if (plainLenSigned != 0 || cipherLenSigned != 0) {
                    setFailure(FailureCode::FORMAT_ERROR, "READ_TERMINATOR", "Malformed framed archive terminator");
                }
                break;
            }
            uint64_t frameIndex = static_cast<uint64_t>(frameIndexSigned);
            if (frameIndex != expectedIdx) {
                setFailure(FailureCode::FORMAT_ERROR, "READ_FRAME_SEQ", "Frame sequence interrupted at " + std::to_string(expectedIdx));
                break;
            }
            if (plainLenSigned <= 0 || static_cast<uint32_t>(plainLenSigned) > maxFrameBytes_) {
                setFailure(FailureCode::FORMAT_ERROR, "READ_FRAME_LEN", "Invalid plaintext frame length: " + std::to_string(plainLenSigned));
                break;
            }
            uint32_t plainLen = static_cast<uint32_t>(plainLenSigned);
            if (cipherLenSigned < static_cast<int32_t>(plainLen + 16u) ||
                cipherLenSigned > static_cast<int32_t>(plainLen + 32u)) {
                setFailure(FailureCode::FORMAT_ERROR, "READ_FRAME_CIPHER_LEN", "Invalid ciphertext length: " + std::to_string(cipherLenSigned));
                break;
            }
            uint32_t cipherLen = static_cast<uint32_t>(cipherLenSigned);

            NativeBufferPool::ScopedBuffer cipherBuf = cipherPool_.acquire([this]() {
                return hasError() || control_.isCancelled();
            });
            if (!cipherBuf.valid()) {
                if (control_.isCancelled()) setFailure(FailureCode::CANCELLED, "ACQUIRE_CIPHER_DEC", "Cancelled");
                break;
            }

            if (!readFully(inFd_, cipherBuf.data(), cipherLen, e)) {
                cipherBuf.release();
                setFailure(FailureCode::FORMAT_ERROR, "READ_CIPHER_BODY", "Truncated frame payload at frame " + std::to_string(frameIndex), e);
                break;
            }
            if (archiveSha_ != nullptr) {
                archiveSha_->update(cipherBuf.data(), cipherLen);
            }

            totalCiphertextBytes_.fetch_add(cipherLen, std::memory_order_relaxed);
            totalFrames_.fetch_add(1ULL, std::memory_order_relaxed);
            ++expectedIdx;

            DecryptInputFrame item;
            item.index = frameIndex;
            item.expectedPlainLen = plainLen;
            item.cipherLen = cipherLen;
            item.cipherBuf = std::move(cipherBuf);
            {
                std::lock_guard<std::mutex> lock(inMutex_);
                inQueue_.push_back(std::move(item));
            }
            inCv_.notify_one();
        }
        {
            std::lock_guard<std::mutex> lock(inMutex_);
            readerDone_ = true;
        }
        inCv_.notify_all();
    }

    void workerLoop() {
        Gcm256Context gcm;
        if (!gcm.init(key_)) {
            setFailure(FailureCode::CRYPTO_ERROR, "INIT_GCM_DEC", "Failed to initialize decrypt AES-256-GCM worker");
            cipherPool_.shutdown();
            plainPool_.shutdown();
            return;
        }

        while (true) {
            DecryptInputFrame job;
            {
                std::unique_lock<std::mutex> lock(inMutex_);
                inCv_.wait(lock, [this]() {
                    return !inQueue_.empty() || readerDone_ || hasError() || control_.isCancelled();
                });
                if (hasError() || control_.isCancelled()) break;
                if (inQueue_.empty()) {
                    if (readerDone_) break;
                    continue;
                }
                job = std::move(inQueue_.front());
                inQueue_.pop_front();
            }

            NativeBufferPool::ScopedBuffer plainBuf = plainPool_.acquire([this]() {
                return hasError() || control_.isCancelled();
            });
            if (!plainBuf.valid()) {
                job.cipherBuf.release();
                if (control_.isCancelled()) setFailure(FailureCode::CANCELLED, "ACQUIRE_PLAIN_DEC", "Cancelled");
                break;
            }

            size_t outPlainLen = 0;
            bool ok = gcm.decryptFrame(
                baseNonce_,
                job.index,
                aadHeader_.empty() ? nullptr : aadHeader_.data(),
                aadHeader_.size(),
                job.cipherBuf.data(),
                job.cipherLen,
                plainBuf.data(),
                plainBuf.capacity(),
                outPlainLen
            );
            job.cipherBuf.release();

            if (!ok || outPlainLen != job.expectedPlainLen) {
                plainBuf.release();
                setFailure(FailureCode::AUTH_FAILED, "DECRYPT_AUTH", "AES-256-GCM tag verification failed at frame " + std::to_string(job.index));
                cipherPool_.shutdown();
                plainPool_.shutdown();
                readyCv_.notify_all();
                break;
            }

            DecryptedOutFrame out;
            out.index = job.index;
            out.plainLen = outPlainLen;
            out.plainBuf = std::move(plainBuf);
            {
                std::lock_guard<std::mutex> lock(readyMutex_);
                readyMap_.emplace(out.index, std::move(out));
            }
            readyCv_.notify_one();
        }

        if (activeWorkers_.fetch_sub(1, std::memory_order_acq_rel) == 1) {
            {
                std::lock_guard<std::mutex> lock(readyMutex_);
                workersDone_ = true;
            }
            readyCv_.notify_all();
        }
    }

    void setFailure(FailureCode code, const std::string& stage, const std::string& msg, int errNo = 0) {
        std::lock_guard<std::mutex> lock(errMutex_);
        if (failure_.ok()) {
            failure_.code = code;
            failure_.stage = stage;
            failure_.errNo = errNo;
            failure_.message = msg;
            errorFlag_.store(true, std::memory_order_release);
            readyCv_.notify_all();
        }
    }

    int inFd_;
    StreamingSha256* archiveSha_;
    std::vector<uint8_t> aadHeader_;
    uint32_t maxFrameBytes_;
    PipelineControl& control_;

    uint8_t key_[32]{};
    uint8_t baseNonce_[12]{};
    uint32_t workers_ = 2;

    NativeBufferPool cipherPool_;
    NativeBufferPool plainPool_;

    std::thread readerThread_;
    std::vector<std::thread> workerThreads_;
    std::atomic<uint32_t> activeWorkers_{workers_};

    std::mutex inMutex_;
    std::condition_variable inCv_;
    std::deque<DecryptInputFrame> inQueue_;
    bool readerDone_ = false;

    std::mutex readyMutex_;
    std::condition_variable readyCv_;
    std::map<uint64_t, DecryptedOutFrame> readyMap_;
    bool workersDone_ = false;

    uint64_t nextConsumeIdx_ = 0;
    NativeBufferPool::ScopedBuffer curFrame_;
    size_t curOffset_ = 0;
    size_t curLen_ = 0;

    std::atomic<uint64_t> totalFrames_{0};
    std::atomic<uint64_t> totalPlaintextBytes_{0};
    std::atomic<uint64_t> totalCiphertextBytes_{0};
    std::atomic<bool> errorFlag_{false};
    mutable std::mutex errMutex_;
    NativeFailure failure_{};
};

// Pull reader for Gunzip + DataInputStream bytecode parser inside native verify & decrypt
class GunzipPullReader {
public:
    explicit GunzipPullReader(FramedDecryptStream& src) : src_(src) {
        inBuf_.resize(256u * 1024u);
        outBuf_.resize(256u * 1024u);
    }

    ~GunzipPullReader() {
        if (zInit_) {
            inflateEnd(&zs_);
            zInit_ = false;
        }
    }

    bool init(NativeFailure& err) {
        std::memset(&zs_, 0, sizeof(zs_));
        if (inflateInit2(&zs_, 16 + MAX_WBITS) != Z_OK) {
            err.code = FailureCode::FORMAT_ERROR;
            err.stage = "INIT_GUNZIP";
            err.message = "Unable to initialize zlib GZIP decompressor";
            return false;
        }
        zInit_ = true;
        return true;
    }

    bool readExact(uint8_t* dst, size_t n, NativeFailure& err) {
        size_t copied = 0;
        while (copied < n) {
            if (outPos_ < outLen_) {
                size_t take = std::min(n - copied, outLen_ - outPos_);
                std::memcpy(dst + copied, outBuf_.data() + outPos_, take);
                outPos_ += take;
                copied += take;
                continue;
            }
            if (!refill(err)) return false;
            if (eof_ && outPos_ >= outLen_) {
                err.code = FailureCode::FORMAT_ERROR;
                err.stage = "READ_BYTECODE";
                err.message = "Unexpected EOF inside compressed NovaAc bytecode stream";
                return false;
            }
        }
        return true;
    }

    bool readByte(uint8_t& b, NativeFailure& err) { return readExact(&b, 1, err); }

    bool readBool(bool& out, NativeFailure& err) {
        uint8_t b = 0;
        if (!readByte(b, err)) return false;
        out = (b != 0);
        return true;
    }

    bool readInt32BE(int32_t& out, NativeFailure& err) {
        uint8_t buf[4];
        if (!readExact(buf, 4, err)) return false;
        out = static_cast<int32_t>(Gcm256Context::readBigEndian32(buf));
        return true;
    }

    bool readInt64BE(int64_t& out, NativeFailure& err) {
        uint8_t buf[8];
        if (!readExact(buf, 8, err)) return false;
        out = static_cast<int64_t>(Gcm256Context::readBigEndian64(buf));
        return true;
    }

    bool readVarInt(int32_t& out, NativeFailure& err) {
        uint32_t val = 0;
        int shift = 0;
        while (shift < 35) {
            uint8_t b = 0;
            if (!readByte(b, err)) return false;
            val |= static_cast<uint32_t>(b & 0x7Fu) << shift;
            if ((b & 0x80u) == 0u) {
                out = static_cast<int32_t>(val);
                return true;
            }
            shift += 7;
        }
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "READ_VARINT";
        err.message = "Variable-length int32 overflow";
        return false;
    }

    bool readVarLong(int64_t& out, NativeFailure& err) {
        uint64_t val = 0;
        int shift = 0;
        while (shift < 64) {
            uint8_t b = 0;
            if (!readByte(b, err)) return false;
            val |= static_cast<uint64_t>(b & 0x7FULL) << shift;
            if ((b & 0x80u) == 0u) {
                out = static_cast<int64_t>(val);
                return true;
            }
            shift += 7;
        }
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "READ_VARLONG";
        err.message = "Variable-length int64 overflow";
        return false;
    }

    bool readUTF(std::string& out, NativeFailure& err) {
        uint8_t lenBuf[2];
        if (!readExact(lenBuf, 2, err)) return false;
        uint16_t len = static_cast<uint16_t>((static_cast<uint16_t>(lenBuf[0]) << 8) | static_cast<uint16_t>(lenBuf[1]));
        if (len == 0) {
            out.clear();
            return true;
        }
        std::vector<uint8_t> tmp(len);
        if (!readExact(tmp.data(), len, err)) return false;
        out = fromModifiedUtf8(tmp.data(), len);
        return true;
    }

private:
    bool refill(NativeFailure& err) {
        if (eof_) return true;
        outPos_ = 0;
        outLen_ = 0;
        while (outLen_ == 0) {
            if (zs_.avail_in == 0 && !srcEof_) {
                ssize_t got = src_.read(inBuf_.data(), inBuf_.size());
                if (got < 0) {
                    err = src_.failure();
                    if (err.ok()) {
                        err.code = FailureCode::FORMAT_ERROR;
                        err.stage = "DECRYPT_READ";
                        err.message = "Failed reading decrypted stream";
                    }
                    return false;
                }
                if (got == 0) {
                    srcEof_ = true;
                } else {
                    zs_.next_in = reinterpret_cast<Bytef*>(inBuf_.data());
                    zs_.avail_in = static_cast<uInt>(got);
                }
            }
            zs_.next_out = reinterpret_cast<Bytef*>(outBuf_.data());
            zs_.avail_out = static_cast<uInt>(outBuf_.size());
            int rc = inflate(&zs_, Z_NO_FLUSH);
            outLen_ = outBuf_.size() - zs_.avail_out;
            if (rc == Z_STREAM_END) {
                // Support concatenated GZIP members
                if (zs_.avail_in > 0 || !srcEof_) {
                    inflateReset(&zs_);
                    if (outLen_ > 0) return true;
                    continue;
                }
                eof_ = true;
                return true;
            }
            if (rc == Z_BUF_ERROR && srcEof_ && zs_.avail_in == 0) {
                eof_ = true;
                return true;
            }
            if (rc != Z_OK && rc != Z_BUF_ERROR) {
                err.code = FailureCode::FORMAT_ERROR;
                err.stage = "INFLATE_GZIP";
                err.message = "Corrupt GZIP stream in NovaAc archive (zlib err=" + std::to_string(rc) + ")";
                return false;
            }
            if (outLen_ > 0) return true;
        }
        return true;
    }

    FramedDecryptStream& src_;
    z_stream zs_{};
    bool zInit_ = false;
    bool srcEof_ = false;
    bool eof_ = false;
    std::vector<uint8_t> inBuf_;
    std::vector<uint8_t> outBuf_;
    size_t outPos_ = 0;
    size_t outLen_ = 0;
};

}  // namespace

// ============================================================================
// Native Streaming Export Implementation
// ============================================================================

ExportOutcome runNativeExport(
    ExportConfig& config,
    std::vector<TrackSpec>& tracks,
    PipelineControl& control,
    const ProgressCallback& onProgress
) {
    ExportOutcome outcome;

    auto closeTrackOwnedFds = [&tracks]() {
        for (auto& t : tracks) {
            if (t.sourceFd >= 0) {
                ::close(t.sourceFd);
                t.sourceFd = -1;
            }
        }
    };

    if (config.rawKey.size() != 32 || config.baseNonce.size() != 12) {
        closeTrackOwnedFds();
        outcome.failure.code = FailureCode::CRYPTO_ERROR;
        outcome.failure.stage = "VALIDATE_CONFIG";
        outcome.failure.message = "Invalid AES-256-GCM key or nonce size";
        return outcome;
    }

    const bool isStaging = !config.stagingPartialPath.empty() && !config.stagingFinalPath.empty();
    ScopedFd outFdHolder;
    int outFd = -1;
    if (isStaging) {
        unlinkQuietly(config.stagingPartialPath);
        unlinkQuietly(config.stagingFinalPath);
        if (!openTruncateWrite(config.stagingPartialPath, outFdHolder, outcome.failure)) {
            closeTrackOwnedFds();
            return outcome;
        }
        outFd = outFdHolder.get();
    } else if (config.destFd >= 0) {
        outFd = config.destFd;
        if (config.ownsDestFd) {
            outFdHolder.reset(config.destFd, true);
        }
    } else {
        closeTrackOwnedFds();
        outcome.failure.code = FailureCode::DESTINATION_OPEN_FAILED;
        outcome.failure.stage = "OPEN_OUTPUT";
        outcome.failure.message = "No staging path or destination file descriptor provided";
        return outcome;
    }

    uint32_t clampedFrame = std::clamp<uint32_t>(
        config.framePlaintextBytes,
        static_cast<uint32_t>(NativeBufferPool::kMinBlockBytes),
        static_cast<uint32_t>(NativeBufferPool::kMaxBlockBytes)
    );
    uint32_t clampedWorkers = std::clamp<uint32_t>(config.workerCount, 1u, 4u);

    StreamingSha256 archiveSha;

    // 1. Write unencrypted container header: "NOVAAC5" + int32(headerBytes.size) + headerBytes + byte(12) + baseNonce
    int64_t headerBytesWritten = 0;
    {
        std::vector<uint8_t> prefix;
        prefix.reserve(kMagicLen + 4u + config.headerBytes.size() + 1u + 12u);
        prefix.insert(prefix.end(), kMagic, kMagic + kMagicLen);
        uint8_t lenBe[4];
        Gcm256Context::writeBigEndian32(lenBe, static_cast<uint32_t>(config.headerBytes.size()));
        prefix.insert(prefix.end(), lenBe, lenBe + 4);
        prefix.insert(prefix.end(), config.headerBytes.begin(), config.headerBytes.end());
        prefix.push_back(static_cast<uint8_t>(config.baseNonce.size()));
        prefix.insert(prefix.end(), config.baseNonce.begin(), config.baseNonce.end());

        int e = 0;
        if (!writeAll(outFd, prefix.data(), prefix.size(), e)) {
            if (isStaging) unlinkQuietly(config.stagingPartialPath);
            closeTrackOwnedFds();
            outcome.failure.code = classifyErrno(e, !isStaging);
            outcome.failure.stage = "WRITE_HEADER";
            outcome.failure.errNo = e;
            outcome.failure.message = "Failed writing NovaAc outer header";
            return outcome;
        }
        archiveSha.update(prefix.data(), prefix.size());
        headerBytesWritten = static_cast<int64_t>(prefix.size());
    }

    // 2. Initialize bounded off-heap AES-256-GCM worker coordinator + GZIP encoder
    FramedEncryptCoordinator encryptor(
        outFd,
        &archiveSha,
        config.rawKey.data(),
        config.baseNonce.data(),
        config.headerBytes,
        clampedFrame,
        clampedWorkers,
        control
    );
    encryptor.setIsStaging(isStaging);

    // Zero raw key bytes immediately once copied into worker key material
    mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
    config.rawKey.clear();

    if (!encryptor.start()) {
        if (isStaging) unlinkQuietly(config.stagingPartialPath);
        closeTrackOwnedFds();
        outcome.failure = encryptor.failure();
        return outcome;
    }

    StreamingGzipEncoder gzip(encryptor, config.zeroDeflateAudio);
    if (!gzip.start()) {
        encryptor.stopWorkers();
        if (isStaging) unlinkQuietly(config.stagingPartialPath);
        closeTrackOwnedFds();
        outcome.failure.code = FailureCode::STAGING_WRITE_FAILED;
        outcome.failure.stage = "START_GZIP";
        outcome.failure.message = "Unable to initialize GZIP stream encoder";
        return outcome;
    }

    // Dedicated small 2-block native read pool (max 1 MiB total) so file reads overlap with packing/encryption
    NativeBufferPool readPool(2u, std::min<size_t>(clampedFrame, 512u * 1024u));
    if (!readPool.initialized()) {
        encryptor.stopWorkers();
        if (isStaging) unlinkQuietly(config.stagingPartialPath);
        closeTrackOwnedFds();
        outcome.failure.code = FailureCode::MEMORY_PRESSURE;
        outcome.failure.stage = "INIT_READ_POOL";
        outcome.failure.message = "Unable to allocate native read pool";
        return outcome;
    }

    const uint64_t startedMs = nowMs();
    uint64_t lastProgressMs = 0;
    uint64_t lastSpeedMs = startedMs;
    int64_t lastSpeedBytes = 0;
    int64_t bytesPerSec = 0;

    int64_t sourceBytesCopied = 0;
    int32_t includedCount = 0;
    int32_t skippedCount = 0;

    auto emitProgress = [&](NativeStage st, int32_t trackIdx, int64_t curBytes, int64_t curTotal, bool force) {
        if (!onProgress) return;
        uint64_t now = nowMs();
        if (!force && (now - lastProgressMs) < kProgressThrottleMs) return;
        lastProgressMs = now;
        uint64_t elapsed = now - lastSpeedMs;
        if (elapsed >= 350ULL) {
            int64_t delta = std::max<int64_t>(0, sourceBytesCopied - lastSpeedBytes);
            bytesPerSec = (delta * 1000LL) / static_cast<int64_t>(elapsed);
            lastSpeedMs = now;
            lastSpeedBytes = sourceBytesCopied;
        }
        onProgress(
            st,
            trackIdx,
            static_cast<int32_t>(tracks.size()),
            curBytes,
            curTotal,
            sourceBytesCopied,
            headerBytesWritten + encryptor.rawBytesWritten(),
            includedCount,
            skippedCount,
            bytesPerSec
        );
    };

    emitProgress(NativeStage::WRITING_METADATA, 0, 0, 0, true);

    bool streamOk =
        gzip.writeByte(OP_META_NAME) && gzip.writeUTF(config.collectionName) &&
        gzip.writeByte(OP_META_SOURCE) && gzip.writeUTF(config.sourceType) &&
        gzip.writeByte(OP_META_TIMESTAMP) && gzip.writeUTF(config.createdAt);

    if (!streamOk) {
        outcome.failure = encryptor.failure();
        if (outcome.failure.ok()) {
            outcome.failure.code = FailureCode::STAGING_WRITE_FAILED;
            outcome.failure.stage = "WRITE_COLLECTION_META";
            outcome.failure.message = "Failed writing collection metadata";
        }
    }

    for (size_t idx = 0; idx < tracks.size() && streamOk; ++idx) {
        waitWhilePaused(control);
        if (control.isCancelled()) {
            outcome.failure.code = FailureCode::CANCELLED;
            outcome.failure.trackIndex = static_cast<int32_t>(idx);
            outcome.failure.trackTitle = tracks[idx].title;
            outcome.failure.stage = "CANCELLED";
            outcome.failure.message = "NovaAc export cancelled";
            streamOk = false;
            break;
        }

        TrackSpec& tr = tracks[idx];
        streamOk =
            gzip.writeByte(OP_TRACK_BEGIN) &&
            gzip.writeByte(OP_TRACK_STABLE_ID) && gzip.writeUTF(tr.stableId) &&
            gzip.writeByte(OP_TRACK_TITLE) && gzip.writeUTF(tr.title) &&
            gzip.writeByte(OP_TRACK_ARTIST) && gzip.writeUTF(tr.artist) &&
            gzip.writeByte(OP_TRACK_ALBUM) && gzip.writeUTF(tr.album) &&
            gzip.writeByte(OP_TRACK_ARTWORK) && gzip.writeUTF(tr.artworkUri) &&
            gzip.writeByte(OP_TRACK_DURATION) && gzip.writeVarInt(std::max(0, tr.durationMs)) &&
            gzip.writeByte(OP_TRACK_EXPLICIT) && gzip.writeByte(tr.isExplicit ? 1 : 0) &&
            gzip.writeByte(OP_TRACK_ARTIST_IDS) && gzip.writeUTF(tr.artistIds);

        if (!streamOk) {
            outcome.failure = encryptor.failure();
            if (outcome.failure.ok()) {
                outcome.failure.code = FailureCode::STAGING_WRITE_FAILED;
                outcome.failure.trackIndex = static_cast<int32_t>(idx);
                outcome.failure.trackTitle = tr.title;
                outcome.failure.stage = "WRITE_TRACK_META";
                outcome.failure.message = "Failed writing track metadata";
            }
            break;
        }

        if (tr.hasAudio) {
            ScopedFd ownedTrackFd;
            int trackFd = -1;
            int64_t expectedLen = tr.expectedBytes;

            if (!tr.sourcePath.empty()) {
                if (!openReadOnly(tr.sourcePath, ownedTrackFd, expectedLen, outcome.failure, static_cast<int32_t>(idx), tr.title)) {
                    streamOk = false;
                    break;
                }
                trackFd = ownedTrackFd.get();
            } else if (tr.sourceFd >= 0) {
                ownedTrackFd.reset(tr.sourceFd, true);
                tr.sourceFd = -1;
                trackFd = ownedTrackFd.get();
                adviseSequential(trackFd);
                int statErr = 0;
                int64_t statLen = -1;
                if (statFileSize(trackFd, statLen, statErr) && statLen > 0) {
                    expectedLen = statLen;
                }
            } else {
                outcome.failure.code = FailureCode::SOURCE_OPEN_FAILED;
                outcome.failure.trackIndex = static_cast<int32_t>(idx);
                outcome.failure.trackTitle = tr.title;
                outcome.failure.stage = "OPEN_SOURCE";
                outcome.failure.message = "Missing audio path and descriptor for downloaded track";
                streamOk = false;
                break;
            }

            if (expectedLen <= 0) {
                outcome.failure.code = FailureCode::SOURCE_EMPTY;
                outcome.failure.trackIndex = static_cast<int32_t>(idx);
                outcome.failure.trackTitle = tr.title;
                outcome.failure.stage = "VALIDATE_SOURCE";
                outcome.failure.message = "Audio payload expected length is <= 0 bytes";
                streamOk = false;
                break;
            }

            std::string ext = safeAudioExtension(tr.audioContainer);
            streamOk =
                gzip.writeByte(OP_AUDIO_CONTAINER) && gzip.writeUTF(ext) &&
                gzip.writeByte(OP_AUDIO_FILE_NAME) && gzip.writeUTF(tr.audioFileName) &&
                gzip.writeByte(OP_AUDIO_PAYLOAD) &&
                gzip.writeInt64BE(-1LL) &&
                gzip.writeVarLong(static_cast<uint64_t>(expectedLen));

            if (!streamOk) {
                outcome.failure = encryptor.failure();
                if (outcome.failure.ok()) {
                    outcome.failure.code = FailureCode::STAGING_WRITE_FAILED;
                    outcome.failure.trackIndex = static_cast<int32_t>(idx);
                    outcome.failure.trackTitle = tr.title;
                    outcome.failure.stage = "WRITE_AUDIO_HEADER";
                    outcome.failure.message = "Failed writing audio bytecode header";
                }
                break;
            }

            // Overlapped async file reader + hash/CRC/pack loop
            StreamingSha256 trackSha;
            uLong trackCrc = crc32(0L, Z_NULL, 0);
            int64_t trackCopied = 0;

            std::mutex rqMutex;
            std::condition_variable rqCv;
            std::deque<RawAudioChunk> rq;
            bool rqDone = false;
            int rqErrNo = 0;
            bool rqReadFailed = false;

            std::atomic<bool> abortReader{false};

            std::thread readerThread([&]() {
                while (!abortReader.load(std::memory_order_acquire) &&
                       !control.isCancelled() && !encryptor.hasError()) {
                    NativeBufferPool::ScopedBuffer buf = readPool.acquire([&]() {
                        return abortReader.load(std::memory_order_acquire) ||
                               control.isCancelled() || encryptor.hasError();
                    });
                    if (!buf.valid()) break;
                    size_t nRead = 0;
                    int e = 0;
                    if (!readChunk(trackFd, buf.data(), buf.capacity(), nRead, e)) {
                        buf.release();
                        {
                            std::lock_guard<std::mutex> lock(rqMutex);
                            rqReadFailed = true;
                            rqErrNo = e;
                            rqDone = true;
                        }
                        rqCv.notify_one();
                        return;
                    }
                    if (nRead == 0) {
                        buf.release();
                        {
                            std::lock_guard<std::mutex> lock(rqMutex);
                            RawAudioChunk eofChunk;
                            eofChunk.eof = true;
                            rq.push_back(std::move(eofChunk));
                            rqDone = true;
                        }
                        rqCv.notify_one();
                        return;
                    }
                    RawAudioChunk chunk;
                    chunk.len = nRead;
                    chunk.buf = std::move(buf);
                    {
                        std::lock_guard<std::mutex> lock(rqMutex);
                        rq.push_back(std::move(chunk));
                    }
                    rqCv.notify_one();
                }
                {
                    std::lock_guard<std::mutex> lock(rqMutex);
                    rqDone = true;
                }
                rqCv.notify_one();
            });

            while (true) {
                RawAudioChunk chunk;
                {
                    std::unique_lock<std::mutex> lock(rqMutex);
                    rqCv.wait(lock, [&]() {
                        return !rq.empty() || rqDone || control.isCancelled() || encryptor.hasError();
                    });
                    if (control.isCancelled()) {
                        outcome.failure.code = FailureCode::CANCELLED;
                        outcome.failure.trackIndex = static_cast<int32_t>(idx);
                        outcome.failure.trackTitle = tr.title;
                        outcome.failure.stage = "CANCELLED";
                        outcome.failure.message = "NovaAc export cancelled";
                        streamOk = false;
                        break;
                    }
                    if (encryptor.hasError()) {
                        outcome.failure = encryptor.failure();
                        streamOk = false;
                        break;
                    }
                    if (rq.empty()) {
                        if (rqReadFailed) {
                            outcome.failure.code = FailureCode::SOURCE_OPEN_FAILED;
                            outcome.failure.trackIndex = static_cast<int32_t>(idx);
                            outcome.failure.trackTitle = tr.title;
                            outcome.failure.stage = "READ_AUDIO";
                            outcome.failure.byteOffset = trackCopied;
                            outcome.failure.errNo = rqErrNo;
                            outcome.failure.message = "Read error while streaming track audio";
                            streamOk = false;
                        }
                        break;
                    }
                    chunk = std::move(rq.front());
                    rq.pop_front();
                }
                if (chunk.eof) {
                    break;
                }
                if (chunk.len > 0) {
                    trackSha.update(chunk.buf.data(), chunk.len);
                    trackCrc = crc32(trackCrc, chunk.buf.data(), static_cast<uInt>(chunk.len));
                    bool wrote = gzip.write(chunk.buf.data(), chunk.len);
                    chunk.buf.release();
                    if (!wrote) {
                        outcome.failure = encryptor.failure();
                        if (outcome.failure.ok()) {
                            outcome.failure.code = FailureCode::STAGING_WRITE_FAILED;
                            outcome.failure.trackIndex = static_cast<int32_t>(idx);
                            outcome.failure.trackTitle = tr.title;
                            outcome.failure.stage = "WRITE_AUDIO_BYTES";
                            outcome.failure.byteOffset = trackCopied;
                            outcome.failure.message = "Failed compressing/encrypting audio bytes";
                        }
                        streamOk = false;
                        break;
                    }
                    trackCopied += static_cast<int64_t>(chunk.len);
                    sourceBytesCopied += static_cast<int64_t>(chunk.len);
                    emitProgress(
                        NativeStage::COPYING_PAYLOAD,
                        static_cast<int32_t>(idx + 1),
                        trackCopied,
                        expectedLen,
                        trackCopied >= expectedLen
                    );
                }
            }

            if (!streamOk) {
                abortReader.store(true, std::memory_order_release);
                readPool.shutdown();
            }
            if (readerThread.joinable()) readerThread.join();
            {
                std::lock_guard<std::mutex> lock(rqMutex);
                rq.clear();
            }
            if (!streamOk) break;

            // Validate bytesRead > 0 and exact length match
            if (trackCopied <= 0 || trackCopied != expectedLen) {
                outcome.failure.code = (trackCopied <= 0) ? FailureCode::SOURCE_EMPTY : FailureCode::SOURCE_CHANGED;
                outcome.failure.trackIndex = static_cast<int32_t>(idx);
                outcome.failure.trackTitle = tr.title;
                outcome.failure.stage = "VERIFY_TRACK_BYTES";
                outcome.failure.byteOffset = trackCopied;
                outcome.failure.message = "Track byte count mismatch (read=" + std::to_string(trackCopied) +
                                          ", expected=" + std::to_string(expectedLen) + ")";
                streamOk = false;
                break;
            }

            std::string shaHex;
            if (!trackSha.finishHex(shaHex)) {
                outcome.failure.code = FailureCode::CRYPTO_ERROR;
                outcome.failure.trackIndex = static_cast<int32_t>(idx);
                outcome.failure.trackTitle = tr.title;
                outcome.failure.stage = "HASH_TRACK";
                outcome.failure.message = "Failed finalizing track SHA-256";
                streamOk = false;
                break;
            }

            streamOk =
                gzip.writeByte(OP_AUDIO_TRAILER) &&
                gzip.writeUTF(shaHex) &&
                gzip.writeInt64BE(static_cast<int64_t>(trackCrc)) &&
                gzip.writeByte(OP_TRACK_END);

            if (!streamOk) {
                outcome.failure = encryptor.failure();
                if (outcome.failure.ok()) {
                    outcome.failure.code = FailureCode::STAGING_WRITE_FAILED;
                    outcome.failure.trackIndex = static_cast<int32_t>(idx);
                    outcome.failure.trackTitle = tr.title;
                    outcome.failure.stage = "WRITE_AUDIO_TRAILER";
                    outcome.failure.message = "Failed writing track integrity trailer";
                }
                break;
            }

            ++includedCount;
            emitProgress(
                NativeStage::COPYING_PAYLOAD,
                static_cast<int32_t>(idx + 1),
                trackCopied,
                expectedLen,
                true
            );
        } else {
            streamOk = gzip.writeByte(OP_TRACK_END);
            if (!streamOk) {
                outcome.failure = encryptor.failure();
                break;
            }
        }
    }

    if (streamOk) {
        streamOk = gzip.writeByte(OP_ARCHIVE_END) && gzip.finish();
        if (!streamOk && outcome.failure.ok()) {
            outcome.failure = encryptor.failure();
            if (outcome.failure.ok()) {
                outcome.failure.code = FailureCode::STAGING_WRITE_FAILED;
                outcome.failure.stage = "FINISH_GZIP";
                outcome.failure.message = "Failed finishing GZIP stream";
            }
        }
    }

    bool encOk = encryptor.finish(streamOk);
    readPool.shutdown();
    closeTrackOwnedFds();

    if (!streamOk || !encOk) {
        if (outcome.failure.ok()) outcome.failure = encryptor.failure();
        if (outcome.failure.ok()) {
            outcome.failure.code = control.isCancelled() ? FailureCode::CANCELLED : FailureCode::STAGING_WRITE_FAILED;
            outcome.failure.stage = "FINISH_ENCRYPT";
            outcome.failure.message = "Failed finalizing encrypted frames";
        }
        outFdHolder.reset();
        if (isStaging) unlinkQuietly(config.stagingPartialPath);
        outcome.poolStats = encryptor.mergedPoolStats();
        return outcome;
    }

    // Single fdatasync before close + atomic rename
    int syncErr = 0;
    if (!syncData(outFd, syncErr)) {
        outFdHolder.reset();
        if (isStaging) unlinkQuietly(config.stagingPartialPath);
        outcome.failure.code = classifyErrno(syncErr, !isStaging);
        outcome.failure.stage = "FDATASYNC";
        outcome.failure.errNo = syncErr;
        outcome.failure.message = "Failed flushing archive data to storage";
        outcome.poolStats = encryptor.mergedPoolStats();
        return outcome;
    }

    const int64_t expectedTotalArchiveBytes = headerBytesWritten + encryptor.rawBytesWritten();
    int64_t statBytes = -1;
    int statErr = 0;
    if (statFileSize(outFd, statBytes, statErr) && statBytes >= 0) {
        if (statBytes <= 0 || statBytes != expectedTotalArchiveBytes) {
            outFdHolder.reset();
            if (isStaging) unlinkQuietly(config.stagingPartialPath);
            outcome.failure.code = FailureCode::DESTINATION_VERIFICATION_FAILED;
            outcome.failure.stage = "FINAL_STAT";
            outcome.failure.message = "Final archive byte count mismatch (actual=" +
                                      std::to_string(statBytes) + ", expected=" +
                                      std::to_string(expectedTotalArchiveBytes) + ")";
            outcome.poolStats = encryptor.mergedPoolStats();
            return outcome;
        }
    }

    if (isStaging) {
        outFdHolder.reset();
        int renErr = 0;
        if (!atomicRename(config.stagingPartialPath, config.stagingFinalPath, renErr)) {
            unlinkQuietly(config.stagingPartialPath);
            outcome.failure.code = FailureCode::STAGING_WRITE_FAILED;
            outcome.failure.stage = "ATOMIC_RENAME";
            outcome.failure.errNo = renErr;
            outcome.failure.message = "Unable to rename staged archive atomically";
            outcome.poolStats = encryptor.mergedPoolStats();
            return outcome;
        }
    }

    std::string finalArchiveHex;
    archiveSha.finishHex(finalArchiveHex);

    outcome.success = true;
    outcome.archiveBytesWritten = expectedTotalArchiveBytes;
    outcome.sourceBytesCopied = sourceBytesCopied;
    outcome.includedAudioTrackCount = includedCount;
    outcome.skippedAudioTrackCount = skippedCount;
    outcome.framesWritten = encryptor.framesWritten();
    outcome.archiveSha256Hex = std::move(finalArchiveHex);
    outcome.poolStats = encryptor.mergedPoolStats();
    return outcome;
}

namespace {

struct ParsedOuterHeader {
    std::vector<uint8_t> headerBytes;
    uint8_t baseNonce[12]{};
    uint32_t framePlaintextBytes = 512u * 1024u;
    std::string protocol;
    std::string collectionName;
    std::string sourceType;
};

bool readOuterHeader(int inFd, StreamingSha256* archiveSha, ParsedOuterHeader& out, NativeFailure& err) {
    uint8_t magic[kMagicLen];
    int e = 0;
    if (!readFully(inFd, magic, kMagicLen, e)) {
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "READ_MAGIC";
        err.errNo = e;
        err.message = "Unable to read NovaAc magic header";
        return false;
    }
    if (std::memcmp(magic, "NOVAAC", 6) != 0) {
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "VALIDATE_MAGIC";
        err.message = "Not a valid SpotUI NovaAc file";
        return false;
    }
    if (archiveSha != nullptr) archiveSha->update(magic, kMagicLen);

    uint8_t lenBuf[4];
    if (!readFully(inFd, lenBuf, 4, e)) {
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "READ_HEADER_LEN";
        err.errNo = e;
        err.message = "Unable to read NovaAc header length";
        return false;
    }
    if (archiveSha != nullptr) archiveSha->update(lenBuf, 4);

    uint32_t hdrLen = Gcm256Context::readBigEndian32(lenBuf);
    if (hdrLen < 2u || hdrLen > 65536u) {
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "VALIDATE_HEADER_LEN";
        err.message = "Invalid NovaAc header size";
        return false;
    }

    out.headerBytes.resize(hdrLen);
    if (!readFully(inFd, out.headerBytes.data(), hdrLen, e)) {
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "READ_HEADER_META";
        err.errNo = e;
        err.message = "Unable to read NovaAc header metadata";
        return false;
    }
    if (archiveSha != nullptr) archiveSha->update(out.headerBytes.data(), hdrLen);

    std::string metaStr(reinterpret_cast<const char*>(out.headerBytes.data()), out.headerBytes.size());
    size_t start = 0;
    while (start < metaStr.size()) {
        size_t nl = metaStr.find('\n', start);
        std::string line = (nl == std::string::npos) ? metaStr.substr(start) : metaStr.substr(start, nl - start);
        size_t eq = line.find('=');
        if (eq != std::string::npos) {
            std::string k = line.substr(0, eq);
            std::string v = line.substr(eq + 1);
            if (k == "protocol") out.protocol = v;
            else if (k == "collectionName") out.collectionName = v;
            else if (k == "sourceType") out.sourceType = v;
            else if (k == "framePlaintextBytes") {
                long parsed = std::strtol(v.c_str(), nullptr, 10);
                if (parsed >= 65536L && parsed <= 4L * 1024L * 1024L) {
                    out.framePlaintextBytes = static_cast<uint32_t>(parsed);
                }
            }
        }
        if (nl == std::string::npos) break;
        start = nl + 1;
    }

    uint8_t nonceLen = 0;
    if (!readFully(inFd, &nonceLen, 1, e) || nonceLen != 12u) {
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "READ_NONCE";
        err.errNo = e;
        err.message = "Invalid NovaAc frame base nonce length";
        return false;
    }
    if (archiveSha != nullptr) archiveSha->update(&nonceLen, 1);

    if (!readFully(inFd, out.baseNonce, 12, e)) {
        err.code = FailureCode::FORMAT_ERROR;
        err.stage = "READ_NONCE";
        err.errNo = e;
        err.message = "Truncated NovaAc base nonce";
        return false;
    }
    if (archiveSha != nullptr) archiveSha->update(out.baseNonce, 12);
    return true;
}

bool parseFramedBytecodeStream(
    GunzipPullReader& reader,
    const std::string& outputAudioDir,
    bool writeAudioFiles,
    PipelineControl& control,
    std::string& outCollectionName,
    std::string& outSourceType,
    std::vector<RestoredTrackInfo>& outTracks,
    int32_t& outTrackCount,
    int32_t& outAudioTrackCount,
    int64_t& outAudioBytes,
    NativeFailure& err
) {
    std::vector<uint8_t> copyBuf(256u * 1024u);
    RestoredTrackInfo cur;
    bool hasPendingStream = false;
    uLong pendingCrc = 0;
    std::string pendingShaHex;
    std::string pendingPartialPath;
    std::string pendingDestPath;
    int64_t pendingAudioBytes = 0;

    auto resetTrack = [&]() {
        cur = RestoredTrackInfo{};
        cur.audioContainer = "m4a";
        hasPendingStream = false;
        pendingCrc = 0;
        pendingShaHex.clear();
        if (!pendingPartialPath.empty()) unlinkQuietly(pendingPartialPath);
        pendingPartialPath.clear();
        pendingDestPath.clear();
        pendingAudioBytes = 0;
    };

    while (!control.isCancelled()) {
        uint8_t op = 0;
        if (!reader.readByte(op, err)) return false;

        switch (op) {
            case OP_META_NAME:
                if (!reader.readUTF(outCollectionName, err)) return false;
                break;
            case OP_META_SOURCE:
                if (!reader.readUTF(outSourceType, err)) return false;
                break;
            case OP_META_TIMESTAMP: {
                std::string ts;
                if (!reader.readUTF(ts, err)) return false;
                break;
            }
            case OP_TRACK_BEGIN:
                resetTrack();
                break;
            case OP_TRACK_STABLE_ID:
                if (!reader.readUTF(cur.stableId, err)) return false;
                break;
            case OP_TRACK_TITLE:
                if (!reader.readUTF(cur.title, err)) return false;
                break;
            case OP_TRACK_ARTIST:
                if (!reader.readUTF(cur.artist, err)) return false;
                break;
            case OP_TRACK_ALBUM:
                if (!reader.readUTF(cur.album, err)) return false;
                break;
            case OP_TRACK_ARTWORK:
                if (!reader.readUTF(cur.artworkUri, err)) return false;
                break;
            case OP_TRACK_DURATION:
                if (!reader.readVarInt(cur.durationMs, err)) return false;
                break;
            case OP_TRACK_EXPLICIT:
                if (!reader.readBool(cur.isExplicit, err)) return false;
                break;
            case OP_TRACK_ARTIST_IDS:
                if (!reader.readUTF(cur.artistIds, err)) return false;
                break;
            case OP_AUDIO_CONTAINER:
                if (!reader.readUTF(cur.audioContainer, err)) return false;
                break;
            case OP_AUDIO_FILE_NAME:
                if (!reader.readUTF(cur.audioFileName, err)) return false;
                break;
            case OP_AUDIO_SHA256:
                if (!reader.readUTF(cur.audioSha256, err)) return false;
                break;
            case OP_AUDIO_PAYLOAD: {
                int64_t expectedCrc = 0;
                int64_t payloadLen = 0;
                if (!reader.readInt64BE(expectedCrc, err) || !reader.readVarLong(payloadLen, err)) return false;
                if (payloadLen < 0) {
                    err.code = FailureCode::FORMAT_ERROR;
                    err.stage = "VERIFY_PAYLOAD";
                    err.message = "Negative framed audio payload length";
                    return false;
                }

                // Java String.hashCode() signed 32-bit overflow equivalence: h = h * 31 + ch
                int32_t jHash = 0;
                for (unsigned char c : cur.stableId) {
                    jHash = static_cast<int32_t>(static_cast<uint32_t>(jHash) * 31u + static_cast<uint32_t>(c));
                }
                int32_t songId = jHash & 0x7FFFFFFF;
                std::string ext = safeAudioExtension(cur.audioContainer);

                ScopedFd outFd;
                std::string partialPath;
                std::string destPath;
                if (writeAudioFiles && !outputAudioDir.empty()) {
                    destPath = outputAudioDir + "/" + std::to_string(songId) + "." + ext;
                    partialPath = outputAudioDir + "/." + std::to_string(songId) + "." + ext + ".partial";
                    unlinkQuietly(partialPath);
                    if (!openTruncateWrite(partialPath, outFd, err)) return false;
                }

                StreamingSha256 sha;
                uLong crc = crc32(0L, Z_NULL, 0);
                int64_t remaining = payloadLen;
                while (remaining > 0) {
                    if (control.isCancelled()) {
                        outFd.reset();
                        unlinkQuietly(partialPath);
                        err.code = FailureCode::CANCELLED;
                        err.stage = "CANCELLED";
                        err.message = "Cancelled";
                        return false;
                    }
                    size_t req = static_cast<size_t>(std::min<int64_t>(copyBuf.size(), remaining));
                    if (!reader.readExact(copyBuf.data(), req, err)) {
                        outFd.reset();
                        unlinkQuietly(partialPath);
                        return false;
                    }
                    sha.update(copyBuf.data(), req);
                    crc = crc32(crc, copyBuf.data(), static_cast<uInt>(req));
                    if (outFd.valid()) {
                        int we = 0;
                        if (!writeAll(outFd.get(), copyBuf.data(), req, we)) {
                            outFd.reset();
                            unlinkQuietly(partialPath);
                            err.code = classifyErrno(we, true);
                            err.stage = "RESTORE_AUDIO";
                            err.errNo = we;
                            err.trackTitle = cur.title;
                            err.message = "Failed writing restored audio file";
                            return false;
                        }
                    }
                    remaining -= static_cast<int64_t>(req);
                }

                std::string digestHex;
                sha.finishHex(digestHex);
                if (outFd.valid()) {
                    int se = 0;
                    syncData(outFd.get(), se);
                    outFd.reset();
                }

                if (expectedCrc == -1LL) {
                    hasPendingStream = true;
                    pendingCrc = crc;
                    pendingShaHex = digestHex;
                    pendingPartialPath = partialPath;
                    pendingDestPath = destPath;
                    pendingAudioBytes = payloadLen;
                } else {
                    if (static_cast<int64_t>(crc) != expectedCrc) {
                        unlinkQuietly(partialPath);
                        err.code = FailureCode::AUTH_FAILED;
                        err.stage = "VERIFY_CRC32";
                        err.trackTitle = cur.title;
                        err.message = "NovaAc payload CRC32 mismatch for " + cur.title;
                        return false;
                    }
                    if (!cur.audioSha256.empty() && digestHex != cur.audioSha256) {
                        unlinkQuietly(partialPath);
                        err.code = FailureCode::AUTH_FAILED;
                        err.stage = "VERIFY_SHA256";
                        err.trackTitle = cur.title;
                        err.message = "NovaAc payload SHA-256 mismatch for " + cur.title;
                        return false;
                    }
                    if (writeAudioFiles && !destPath.empty()) {
                        unlinkQuietly(destPath);
                        int re = 0;
                        if (!atomicRename(partialPath, destPath, re)) {
                            unlinkQuietly(partialPath);
                            err.code = FailureCode::STAGING_WRITE_FAILED;
                            err.errNo = re;
                            err.stage = "FINALIZE_RESTORED";
                            err.message = "Unable to finalize restored audio for " + cur.title;
                            return false;
                        }
                        cur.restoredAudioPath = destPath;
                    }
                    cur.audioSha256 = digestHex;
                    cur.restoredAudioBytes = payloadLen;
                    if (payloadLen > 0) {
                        ++outAudioTrackCount;
                        outAudioBytes += payloadLen;
                    }
                }
                break;
            }
            case OP_AUDIO_TRAILER: {
                std::string trailerSha;
                int64_t trailerCrc = 0;
                if (!reader.readUTF(trailerSha, err) || !reader.readInt64BE(trailerCrc, err)) return false;
                if (!hasPendingStream) {
                    err.code = FailureCode::FORMAT_ERROR;
                    err.stage = "VERIFY_TRAILER";
                    err.message = "Unexpected NovaAc audio trailer for " + cur.title;
                    return false;
                }
                if (static_cast<int64_t>(pendingCrc) != trailerCrc) {
                    unlinkQuietly(pendingPartialPath);
                    err.code = FailureCode::AUTH_FAILED;
                    err.stage = "VERIFY_TRAILER_CRC32";
                    err.trackTitle = cur.title;
                    err.message = "NovaAc streamed CRC32 mismatch for " + cur.title;
                    return false;
                }
                if (!trailerSha.empty() && pendingShaHex != trailerSha) {
                    unlinkQuietly(pendingPartialPath);
                    err.code = FailureCode::AUTH_FAILED;
                    err.stage = "VERIFY_TRAILER_SHA256";
                    err.trackTitle = cur.title;
                    err.message = "NovaAc streamed SHA-256 mismatch for " + cur.title;
                    return false;
                }
                if (writeAudioFiles && !pendingDestPath.empty()) {
                    unlinkQuietly(pendingDestPath);
                    int re = 0;
                    if (!atomicRename(pendingPartialPath, pendingDestPath, re)) {
                        unlinkQuietly(pendingPartialPath);
                        err.code = FailureCode::STAGING_WRITE_FAILED;
                        err.errNo = re;
                        err.stage = "FINALIZE_RESTORED";
                        err.message = "Unable to finalize restored audio for " + cur.title;
                        return false;
                    }
                    cur.restoredAudioPath = pendingDestPath;
                }
                cur.audioSha256 = pendingShaHex;
                cur.restoredAudioBytes = pendingAudioBytes;
                if (pendingAudioBytes > 0) {
                    ++outAudioTrackCount;
                    outAudioBytes += pendingAudioBytes;
                }
                hasPendingStream = false;
                pendingPartialPath.clear();
                pendingDestPath.clear();
                break;
            }
            case OP_TRACK_END:
                ++outTrackCount;
                outTracks.push_back(std::move(cur));
                break;
            case OP_ARCHIVE_END:
                return true;
            default:
                err.code = FailureCode::FORMAT_ERROR;
                err.stage = "PARSE_OPCODE";
                err.message = "Unknown framed NovaAc opcode: " + std::to_string(op);
                return false;
        }
    }

    err.code = FailureCode::CANCELLED;
    err.stage = "CANCELLED";
    err.message = "Cancelled";
    return false;
}

}  // namespace

VerifyOutcome runNativeVerify(VerifyConfig& config, PipelineControl& control) {
    VerifyOutcome outcome;
    if (config.rawKey.size() != 32) {
        outcome.failure.code = FailureCode::CRYPTO_ERROR;
        outcome.failure.stage = "VERIFY_KEY";
        outcome.failure.message = "Invalid AES-256 key size";
        return outcome;
    }

    ScopedFd fdHolder;
    int inFd = config.archiveFd;
    if (!config.archivePath.empty()) {
        int64_t dummySize = 0;
        if (!openReadOnly(config.archivePath, fdHolder, dummySize, outcome.failure, -1, "")) {
            mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
            return outcome;
        }
        inFd = fdHolder.get();
    } else if (inFd >= 0) {
        fdHolder.reset(inFd, true);
        adviseSequential(inFd);
    } else {
        mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
        outcome.failure.code = FailureCode::SOURCE_OPEN_FAILED;
        outcome.failure.stage = "OPEN_ARCHIVE";
        outcome.failure.message = "No archive path or FD provided";
        return outcome;
    }

    StreamingSha256 archiveSha;
    ParsedOuterHeader hdr;
    if (!readOuterHeader(inFd, &archiveSha, hdr, outcome.failure)) {
        mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
        return outcome;
    }

    if (hdr.protocol != "NovaBytecode-v8-FramedGcm" && hdr.protocol != "NovaBytecode-v7-FramedGcm") {
        mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
        outcome.failure.code = FailureCode::FORMAT_ERROR;
        outcome.failure.stage = "VALIDATE_PROTOCOL";
        outcome.failure.message = "Archive protocol is not framed NovaAc: " + hdr.protocol;
        return outcome;
    }

    std::vector<uint8_t> aadHdr;
    if (hdr.protocol == "NovaBytecode-v8-FramedGcm") {
        aadHdr = hdr.headerBytes;
    }

    FramedDecryptStream decryptor(
        inFd,
        &archiveSha,
        config.rawKey.data(),
        hdr.baseNonce,
        aadHdr,
        hdr.framePlaintextBytes,
        config.workerCount,
        control
    );
    mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
    config.rawKey.clear();

    if (!decryptor.start()) {
        outcome.failure = decryptor.failure();
        return outcome;
    }

    if (config.deepVerifyBytecodeAndAudio) {
        GunzipPullReader gz(decryptor);
        if (!gz.init(outcome.failure)) {
            decryptor.stop();
            return outcome;
        }
        std::string colName = hdr.collectionName;
        std::string srcType = hdr.sourceType;
        std::vector<RestoredTrackInfo> tracks;
        bool ok = parseFramedBytecodeStream(
            gz,
            "",
            false,
            control,
            colName,
            srcType,
            tracks,
            outcome.verifiedTrackCount,
            outcome.verifiedAudioTrackCount,
            outcome.verifiedAudioBytes,
            outcome.failure
        );
        // Drain trailing GZIP / frame terminator cleanly
        if (ok) {
            uint8_t sink[1024];
            while (decryptor.read(sink, sizeof(sink)) > 0) {}
            if (decryptor.hasError()) {
                ok = false;
                outcome.failure = decryptor.failure();
            }
        }
        decryptor.stop();
        if (!ok) {
            outcome.poolStats = decryptor.mergedPoolStats();
            return outcome;
        }
    } else {
        uint8_t sink[64u * 1024u];
        while (true) {
            ssize_t r = decryptor.read(sink, sizeof(sink));
            if (r < 0) {
                outcome.failure = decryptor.failure();
                decryptor.stop();
                outcome.poolStats = decryptor.mergedPoolStats();
                return outcome;
            }
            if (r == 0) break;
        }
        decryptor.stop();
    }

    archiveSha.finishHex(outcome.archiveSha256Hex);
    outcome.success = true;
    outcome.totalFrames = decryptor.totalFrames();
    outcome.totalPlaintextBytes = decryptor.totalPlaintextBytes();
    outcome.totalCiphertextBytes = decryptor.totalCiphertextBytes();
    outcome.poolStats = decryptor.mergedPoolStats();
    return outcome;
}

DecryptImportOutcome runNativeDecryptImport(DecryptImportConfig& config, PipelineControl& control) {
    DecryptImportOutcome outcome;
    if (config.rawKey.size() != 32) {
        outcome.failure.code = FailureCode::CRYPTO_ERROR;
        outcome.failure.stage = "IMPORT_KEY";
        outcome.failure.message = "Invalid AES-256 key size";
        return outcome;
    }

    ScopedFd fdHolder;
    int inFd = config.archiveFd;
    if (!config.archivePath.empty()) {
        int64_t dummySize = 0;
        if (!openReadOnly(config.archivePath, fdHolder, dummySize, outcome.failure, -1, "")) {
            mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
            return outcome;
        }
        inFd = fdHolder.get();
    } else if (inFd >= 0) {
        fdHolder.reset(inFd, true);
        adviseSequential(inFd);
    } else {
        mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
        outcome.failure.code = FailureCode::SOURCE_OPEN_FAILED;
        outcome.failure.stage = "OPEN_ARCHIVE";
        outcome.failure.message = "No archive path or FD provided";
        return outcome;
    }

    ParsedOuterHeader hdr;
    if (!readOuterHeader(inFd, nullptr, hdr, outcome.failure)) {
        mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
        return outcome;
    }
    outcome.collectionName = hdr.collectionName;
    outcome.sourceType = hdr.sourceType;

    std::vector<uint8_t> aadHdr;
    if (hdr.protocol == "NovaBytecode-v8-FramedGcm") {
        aadHdr = hdr.headerBytes;
    }

    FramedDecryptStream decryptor(
        inFd,
        nullptr,
        config.rawKey.data(),
        hdr.baseNonce,
        aadHdr,
        hdr.framePlaintextBytes,
        config.workerCount,
        control
    );
    mbedtls_platform_zeroize(config.rawKey.data(), config.rawKey.size());
    config.rawKey.clear();

    if (!decryptor.start()) {
        outcome.failure = decryptor.failure();
        return outcome;
    }

    GunzipPullReader gz(decryptor);
    if (!gz.init(outcome.failure)) {
        decryptor.stop();
        return outcome;
    }

    int32_t trackCount = 0;
    int64_t audioBytes = 0;
    bool ok = parseFramedBytecodeStream(
        gz,
        config.outputAudioDir,
        true,
        control,
        outcome.collectionName,
        outcome.sourceType,
        outcome.tracks,
        trackCount,
        outcome.importedAudioFileCount,
        audioBytes,
        outcome.failure
    );
    if (ok) {
        uint8_t sink[1024];
        while (decryptor.read(sink, sizeof(sink)) > 0) {}
        if (decryptor.hasError()) {
            ok = false;
            outcome.failure = decryptor.failure();
        }
    }
    decryptor.stop();
    if (!ok) return outcome;

    outcome.success = true;
    outcome.totalFrames = decryptor.totalFrames();
    return outcome;
}

}  // namespace novaac

