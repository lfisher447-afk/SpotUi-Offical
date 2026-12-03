#ifndef NOVAAC_BUFFER_POOL_H
#define NOVAAC_BUFFER_POOL_H

#include <atomic>
#include <condition_variable>
#include <cstddef>
#include <cstdint>
#include <functional>
#include <mutex>
#include <vector>

namespace novaac {

struct PoolStatsSnapshot {
    uint32_t totalBlocks = 0;
    uint32_t blockCapacityBytes = 0;
    uint32_t inUse = 0;
    uint32_t highWaterMark = 0;
    uint64_t bytesAllocated = 0;
    uint64_t waitsCount = 0;
    uint64_t acquireCount = 0;
    uint64_t releaseCount = 0;
};

/**
 * Fixed-capacity off-heap aligned buffer pool.
 *
 * Allocates `blockCount` (4..6) `posix_memalign` blocks of `blockSizeBytes` (256 KiB..1 MiB),
 * zeroizing each block upon release so plaintext audio/key material never lingers off-heap.
 */
class NativeBufferPool {
public:
    static constexpr size_t kMinBlockBytes = 256u * 1024u;
    static constexpr size_t kMaxBlockBytes = 1024u * 1024u;
    static constexpr size_t kMinBlocks = 4u;
    static constexpr size_t kMaxBlocks = 6u;
    static constexpr size_t kMaxTotalBytes = 16u * 1024u * 1024u;

    NativeBufferPool(size_t blockCount, size_t blockSizeBytes);
    ~NativeBufferPool();

    NativeBufferPool(const NativeBufferPool&) = delete;
    NativeBufferPool& operator=(const NativeBufferPool&) = delete;

    class ScopedBuffer {
    public:
        ScopedBuffer() = default;
        ScopedBuffer(NativeBufferPool* pool, uint8_t* ptr, size_t capacity)
            : pool_(pool), ptr_(ptr), capacity_(capacity) {}
        ~ScopedBuffer() { release(); }

        ScopedBuffer(const ScopedBuffer&) = delete;
        ScopedBuffer& operator=(const ScopedBuffer&) = delete;

        ScopedBuffer(ScopedBuffer&& other) noexcept
            : pool_(other.pool_), ptr_(other.ptr_), capacity_(other.capacity_), len_(other.len_) {
            other.pool_ = nullptr;
            other.ptr_ = nullptr;
            other.capacity_ = 0;
            other.len_ = 0;
        }

        ScopedBuffer& operator=(ScopedBuffer&& other) noexcept {
            if (this != &other) {
                release();
                pool_ = other.pool_;
                ptr_ = other.ptr_;
                capacity_ = other.capacity_;
                len_ = other.len_;
                other.pool_ = nullptr;
                other.ptr_ = nullptr;
                other.capacity_ = 0;
                other.len_ = 0;
            }
            return *this;
        }

        uint8_t* data() const { return ptr_; }
        size_t capacity() const { return capacity_; }
        size_t size() const { return len_; }
        void setSize(size_t n) { len_ = n <= capacity_ ? n : capacity_; }
        bool valid() const { return ptr_ != nullptr; }

        void release();

    private:
        NativeBufferPool* pool_ = nullptr;
        uint8_t* ptr_ = nullptr;
        size_t capacity_ = 0;
        size_t len_ = 0;
    };

    /**
     * Blocks until a buffer is available or `shouldCancel()` becomes true or the pool is shut down.
     * Returns an invalid ScopedBuffer (`!valid()`) on cancellation or shutdown.
     */
    ScopedBuffer acquire(const std::function<bool()>& shouldCancel);

    void shutdown();

    bool initialized() const { return initialized_; }
    size_t blockCapacity() const { return blockSizeBytes_; }
    size_t totalBlockCount() const { return totalBlocks_; }

    PoolStatsSnapshot stats() const;

    static void recordGlobalSnapshot(const PoolStatsSnapshot& snap);
    static PoolStatsSnapshot lastGlobalStats();
    static uint64_t totalNativeBytesInPools();

private:
    friend class ScopedBuffer;
    void releaseBlock(uint8_t* ptr);

    size_t blockSizeBytes_ = 0;
    size_t totalBlocks_ = 0;
    bool initialized_ = false;
    bool shutDown_ = false;

    std::vector<uint8_t*> ownedBlocks_;
    std::vector<uint8_t*> freeList_;
    mutable std::mutex mutex_;
    std::condition_variable cv_;

    std::atomic<uint32_t> inUse_{0};
    std::atomic<uint32_t> highWater_{0};
    std::atomic<uint64_t> bytesAllocated_{0};
    std::atomic<uint64_t> waits_{0};
    std::atomic<uint64_t> acquires_{0};
    std::atomic<uint64_t> releases_{0};
};

}  // namespace novaac

#endif  // NOVAAC_BUFFER_POOL_H
