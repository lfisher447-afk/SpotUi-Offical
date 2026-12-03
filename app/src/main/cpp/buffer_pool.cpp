#include "buffer_pool.h"

#include <algorithm>
#include <chrono>
#include <cstdlib>
#include <cstring>

extern "C" {
void mbedtls_platform_zeroize(void* buf, size_t len);
}

namespace novaac {

namespace {
std::mutex gGlobalStatsMutex;
PoolStatsSnapshot gLastSnapshot{};
std::atomic<uint64_t> gActivePoolBytes{0};
}  // namespace

NativeBufferPool::NativeBufferPool(size_t blockCount, size_t blockSizeBytes) {
    size_t clampedSize = std::clamp(blockSizeBytes, kMinBlockBytes, kMaxBlockBytes);
    // Align to 4096-byte page boundary
    clampedSize = (clampedSize + 4095u) & ~size_t(4095u);
    if (clampedSize > kMaxBlockBytes) clampedSize = kMaxBlockBytes;

    size_t maxByBudget = kMaxTotalBytes / clampedSize;
    size_t clampedCount = std::clamp(blockCount, kMinBlocks, std::min(kMaxBlocks, maxByBudget));
    if (clampedCount < kMinBlocks) clampedCount = kMinBlocks;

    blockSizeBytes_ = clampedSize;
    totalBlocks_ = clampedCount;

    ownedBlocks_.reserve(clampedCount);
    freeList_.reserve(clampedCount);

    for (size_t i = 0; i < clampedCount; ++i) {
        void* raw = nullptr;
        if (posix_memalign(&raw, 4096u, clampedSize) != 0 || raw == nullptr) {
            for (uint8_t* ptr : ownedBlocks_) {
                mbedtls_platform_zeroize(ptr, clampedSize);
                std::free(ptr);
            }
            ownedBlocks_.clear();
            freeList_.clear();
            totalBlocks_ = 0;
            initialized_ = false;
            return;
        }
        auto* bytePtr = static_cast<uint8_t*>(raw);
        std::memset(bytePtr, 0, clampedSize);
        ownedBlocks_.push_back(bytePtr);
        freeList_.push_back(bytePtr);
    }

    uint64_t allocated = static_cast<uint64_t>(clampedCount) * static_cast<uint64_t>(clampedSize);
    bytesAllocated_.store(allocated, std::memory_order_relaxed);
    gActivePoolBytes.fetch_add(allocated, std::memory_order_relaxed);
    initialized_ = true;
    recordGlobalSnapshot(stats());
}

NativeBufferPool::~NativeBufferPool() {
    shutdown();
    std::lock_guard<std::mutex> lock(mutex_);
    for (uint8_t* ptr : ownedBlocks_) {
        mbedtls_platform_zeroize(ptr, blockSizeBytes_);
        std::free(ptr);
    }
    ownedBlocks_.clear();
    freeList_.clear();
    uint64_t allocated = bytesAllocated_.exchange(0, std::memory_order_relaxed);
    if (allocated > 0) {
        gActivePoolBytes.fetch_sub(allocated, std::memory_order_relaxed);
    }
    recordGlobalSnapshot(PoolStatsSnapshot{
        static_cast<uint32_t>(totalBlocks_),
        static_cast<uint32_t>(blockSizeBytes_),
        0u,
        highWater_.load(std::memory_order_relaxed),
        0ull,
        waits_.load(std::memory_order_relaxed),
        acquires_.load(std::memory_order_relaxed),
        releases_.load(std::memory_order_relaxed),
    });
}

void NativeBufferPool::shutdown() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        shutDown_ = true;
    }
    cv_.notify_all();
}

NativeBufferPool::ScopedBuffer NativeBufferPool::acquire(const std::function<bool()>& shouldCancel) {
    if (!initialized_) return {};
    std::unique_lock<std::mutex> lock(mutex_);
    bool countedWait = false;
    while (freeList_.empty()) {
        if (shutDown_ || (shouldCancel && shouldCancel())) {
            return {};
        }
        if (!countedWait) {
            waits_.fetch_add(1, std::memory_order_relaxed);
            countedWait = true;
        }
        cv_.wait_for(lock, std::chrono::milliseconds(15));
    }
    if (shutDown_ || (shouldCancel && shouldCancel())) {
        return {};
    }
    uint8_t* ptr = freeList_.back();
    freeList_.pop_back();
    acquires_.fetch_add(1, std::memory_order_relaxed);
    uint32_t cur = inUse_.fetch_add(1, std::memory_order_relaxed) + 1u;
    uint32_t prevMax = highWater_.load(std::memory_order_relaxed);
    while (cur > prevMax && !highWater_.compare_exchange_weak(prevMax, cur, std::memory_order_relaxed)) {
    }
    lock.unlock();
    recordGlobalSnapshot(stats());
    return ScopedBuffer(this, ptr, blockSizeBytes_);
}

void NativeBufferPool::releaseBlock(uint8_t* ptr) {
    if (ptr == nullptr) return;
    mbedtls_platform_zeroize(ptr, blockSizeBytes_);
    {
        std::lock_guard<std::mutex> lock(mutex_);
        freeList_.push_back(ptr);
        releases_.fetch_add(1, std::memory_order_relaxed);
        inUse_.fetch_sub(1, std::memory_order_relaxed);
    }
    cv_.notify_one();
    recordGlobalSnapshot(stats());
}

void NativeBufferPool::ScopedBuffer::release() {
    if (pool_ != nullptr && ptr_ != nullptr) {
        pool_->releaseBlock(ptr_);
    }
    pool_ = nullptr;
    ptr_ = nullptr;
    capacity_ = 0;
    len_ = 0;
}

PoolStatsSnapshot NativeBufferPool::stats() const {
    return PoolStatsSnapshot{
        static_cast<uint32_t>(totalBlocks_),
        static_cast<uint32_t>(blockSizeBytes_),
        inUse_.load(std::memory_order_relaxed),
        highWater_.load(std::memory_order_relaxed),
        bytesAllocated_.load(std::memory_order_relaxed),
        waits_.load(std::memory_order_relaxed),
        acquires_.load(std::memory_order_relaxed),
        releases_.load(std::memory_order_relaxed),
    };
}

void NativeBufferPool::recordGlobalSnapshot(const PoolStatsSnapshot& snap) {
    std::lock_guard<std::mutex> lock(gGlobalStatsMutex);
    gLastSnapshot = snap;
}

PoolStatsSnapshot NativeBufferPool::lastGlobalStats() {
    std::lock_guard<std::mutex> lock(gGlobalStatsMutex);
    return gLastSnapshot;
}

uint64_t NativeBufferPool::totalNativeBytesInPools() {
    return gActivePoolBytes.load(std::memory_order_relaxed);
}

}  // namespace novaac
