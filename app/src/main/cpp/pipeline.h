#ifndef NOVAAC_PIPELINE_H
#define NOVAAC_PIPELINE_H

#include <atomic>
#include <cstdint>
#include <functional>
#include <string>
#include <vector>

#include "buffer_pool.h"
#include "errors.h"

namespace novaac {

struct TrackSpec {
    std::string stableId;
    std::string title;
    std::string artist;
    std::string album;
    std::string artworkUri;
    int32_t durationMs = 0;
    bool isExplicit = false;
    std::string artistIds;
    bool hasAudio = false;
    std::string audioContainer = "m4a";
    std::string audioFileName;
    std::string sourcePath;     // POSIX path, if non-empty
    int32_t sourceFd = -1;      // Detached/owned FD if >= 0 (takes precedence if sourcePath empty)
    int64_t expectedBytes = 0;  // Must be > 0 when hasAudio is true
};

struct ExportConfig {
    std::string collectionName;
    std::string sourceType;
    std::string createdAt;
    std::vector<uint8_t> headerBytes;  // Serialized header metadata + AAD prefix
    std::vector<uint8_t> rawKey;       // 32-byte AES-256 DEK (zeroized after init)
    std::vector<uint8_t> baseNonce;    // 12-byte GCM base nonce
    uint32_t framePlaintextBytes = 512u * 1024u;  // Clamped 256 KiB .. 1 MiB
    uint32_t workerCount = 3u;                    // Clamped 1 .. 4
    bool zeroDeflateAudio = true;

    // Destination: either staged paths OR direct destFd
    std::string stagingPartialPath;
    std::string stagingFinalPath;
    int32_t destFd = -1;
    bool ownsDestFd = false;
};

struct ExportOutcome {
    bool success = false;
    int64_t archiveBytesWritten = 0;
    int64_t sourceBytesCopied = 0;
    int32_t includedAudioTrackCount = 0;
    int32_t skippedAudioTrackCount = 0;
    uint64_t framesWritten = 0;
    std::string archiveSha256Hex;
    PoolStatsSnapshot poolStats{};
    NativeFailure failure{};
};

struct VerifyConfig {
    std::string archivePath;
    int32_t archiveFd = -1;
    std::vector<uint8_t> rawKey;  // 32-byte AES-256 key
    uint32_t workerCount = 3u;
    bool deepVerifyBytecodeAndAudio = true;
};

struct VerifyOutcome {
    bool success = false;
    uint64_t totalFrames = 0;
    uint64_t totalPlaintextBytes = 0;
    uint64_t totalCiphertextBytes = 0;
    int32_t verifiedTrackCount = 0;
    int32_t verifiedAudioTrackCount = 0;
    int64_t verifiedAudioBytes = 0;
    std::string archiveSha256Hex;
    PoolStatsSnapshot poolStats{};
    NativeFailure failure{};
};

struct RestoredTrackInfo {
    std::string stableId;
    std::string title;
    std::string artist;
    std::string album;
    std::string artworkUri;
    int32_t durationMs = 0;
    bool isExplicit = false;
    std::string artistIds;
    std::string audioContainer;
    std::string audioFileName;
    std::string audioSha256;
    std::string restoredAudioPath;
    int64_t restoredAudioBytes = 0;
};

struct DecryptImportConfig {
    std::string archivePath;
    int32_t archiveFd = -1;
    std::string outputAudioDir;
    std::vector<uint8_t> rawKey;
    uint32_t workerCount = 3u;
};

struct DecryptImportOutcome {
    bool success = false;
    std::string collectionName;
    std::string sourceType;
    std::vector<RestoredTrackInfo> tracks;
    int32_t importedAudioFileCount = 0;
    uint64_t totalFrames = 0;
    NativeFailure failure{};
};

/** Stage ordinals matching Kotlin ExportStage mapping. */
enum class NativeStage : int32_t {
    WRITING_METADATA = 2,
    COPYING_PAYLOAD = 4,
    BUILDING_STAGE = 6,
    VERIFYING_STAGE = 7,
    FINALIZING = 11,
};

using ProgressCallback = std::function<void(
    NativeStage stage,
    int32_t trackIndex,
    int32_t totalTracks,
    int64_t curTrackBytes,
    int64_t curTrackTotal,
    int64_t sourceProcessed,
    int64_t archiveWritten,
    int32_t includedCount,
    int32_t skippedCount,
    int64_t bytesPerSec
)>;

class PipelineControl {
public:
    void setPaused(bool paused) { paused_.store(paused, std::memory_order_release); }
    bool isPaused() const { return paused_.load(std::memory_order_acquire); }
    void cancel() { cancelled_.store(true, std::memory_order_release); }
    bool isCancelled() const { return cancelled_.load(std::memory_order_acquire); }

private:
    std::atomic<bool> paused_{false};
    std::atomic<bool> cancelled_{false};
};

ExportOutcome runNativeExport(
    ExportConfig& config,
    std::vector<TrackSpec>& tracks,
    PipelineControl& control,
    const ProgressCallback& onProgress
);

VerifyOutcome runNativeVerify(
    VerifyConfig& config,
    PipelineControl& control
);

DecryptImportOutcome runNativeDecryptImport(
    DecryptImportConfig& config,
    PipelineControl& control
);

}  // namespace novaac

#endif  // NOVAAC_PIPELINE_H
