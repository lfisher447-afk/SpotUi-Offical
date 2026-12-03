#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <cstring>
#include <string>
#include <vector>

#include "buffer_pool.h"
#include "crypto_gcm.h"
#include "errors.h"
#include "mbedtls/platform_util.h"
#include "pipeline.h"

namespace {

constexpr const char* kLogTag = "NovaAcNative";

std::string jstringToStdString(JNIEnv* env, jstring jstr) {
    if (jstr == nullptr) return "";
    const jsize utf16Len = env->GetStringLength(jstr);
    if (utf16Len <= 0) return "";
    const jchar* chars = env->GetStringChars(jstr, nullptr);
    if (chars == nullptr) return "";
    // Convert UTF-16 to canonical UTF-8 so we handle all Unicode / surrogate pairs consistently
    std::string out;
    out.reserve(static_cast<size_t>(utf16Len) * 2u);
    jsize i = 0;
    while (i < utf16Len) {
        uint32_t cp = chars[i++];
        if (cp >= 0xD800u && cp <= 0xDBFFu && i < utf16Len) {
            uint16_t lo = chars[i];
            if (lo >= 0xDC00u && lo <= 0xDFFFu) {
                ++i;
                cp = 0x10000u + (((cp - 0xD800u) << 10) | (lo - 0xDC00u));
            }
        }
        if (cp <= 0x7Fu) {
            out.push_back(static_cast<char>(cp));
        } else if (cp <= 0x7FFu) {
            out.push_back(static_cast<char>(0xC0u | ((cp >> 6) & 0x1Fu)));
            out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
        } else if (cp <= 0xFFFFu) {
            out.push_back(static_cast<char>(0xE0u | ((cp >> 12) & 0x0Fu)));
            out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
            out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
        } else {
            out.push_back(static_cast<char>(0xF0u | ((cp >> 18) & 0x07u)));
            out.push_back(static_cast<char>(0x80u | ((cp >> 12) & 0x3Fu)));
            out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
            out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
        }
    }
    env->ReleaseStringChars(jstr, chars);
    return out;
}

std::vector<uint8_t> jbyteArrayToVector(JNIEnv* env, jbyteArray arr) {
    if (arr == nullptr) return {};
    jsize len = env->GetArrayLength(arr);
    if (len <= 0) return {};
    std::vector<uint8_t> out(static_cast<size_t>(len));
    env->GetByteArrayRegion(arr, 0, len, reinterpret_cast<jbyte*>(out.data()));
    return out;
}

jstring stdStringToJString(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(s.c_str());
}

std::vector<std::string> jstringArrayToVector(JNIEnv* env, jobjectArray arr) {
    if (arr == nullptr) return {};
    jsize len = env->GetArrayLength(arr);
    std::vector<std::string> out;
    out.reserve(static_cast<size_t>(len));
    for (jsize i = 0; i < len; ++i) {
        auto* elem = static_cast<jstring>(env->GetObjectArrayElement(arr, i));
        out.push_back(jstringToStdString(env, elem));
        if (elem != nullptr) env->DeleteLocalRef(elem);
    }
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeCreateControlHandle(JNIEnv*, jobject) {
    auto* ctrl = new novaac::PipelineControl();
    return reinterpret_cast<jlong>(ctrl);
}

JNIEXPORT void JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeDestroyControlHandle(JNIEnv*, jobject, jlong handle) {
    if (handle == 0L) return;
    auto* ctrl = reinterpret_cast<novaac::PipelineControl*>(handle);
    delete ctrl;
}

JNIEXPORT void JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeSetPaused(JNIEnv*, jobject, jlong handle, jboolean paused) {
    if (handle == 0L) return;
    auto* ctrl = reinterpret_cast<novaac::PipelineControl*>(handle);
    ctrl->setPaused(paused == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeCancelExport(JNIEnv*, jobject, jlong handle) {
    if (handle == 0L) return;
    auto* ctrl = reinterpret_cast<novaac::PipelineControl*>(handle);
    ctrl->cancel();
}

JNIEXPORT jboolean JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeSelfTestCrypto(JNIEnv*, jobject) {
    bool ok = novaac::runGcmSelfTest();
    __android_log_print(ok ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR, kLogTag, "nativeSelfTestCrypto -> %s", ok ? "PASS" : "FAIL");
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlongArray JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeGetBufferPoolStats(JNIEnv* env, jobject) {
    novaac::PoolStatsSnapshot snap = novaac::NativeBufferPool::lastGlobalStats();
    jlong vals[9] = {
        static_cast<jlong>(snap.totalBlocks),
        static_cast<jlong>(snap.blockCapacityBytes),
        static_cast<jlong>(snap.inUse),
        static_cast<jlong>(snap.highWaterMark),
        static_cast<jlong>(snap.bytesAllocated),
        static_cast<jlong>(snap.waitsCount),
        static_cast<jlong>(snap.acquireCount),
        static_cast<jlong>(snap.releaseCount),
        static_cast<jlong>(novaac::NativeBufferPool::totalNativeBytesInPools()),
    };
    jlongArray out = env->NewLongArray(9);
    if (out != nullptr) {
        env->SetLongArrayRegion(out, 0, 9, vals);
    }
    return out;
}

JNIEXPORT jobject JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeExportArchive(
    JNIEnv* env,
    jobject,
    jlong controlHandle,
    jstring jCollectionName,
    jstring jSourceType,
    jstring jCreatedAt,
    jbyteArray jHeaderBytes,
    jbyteArray jRawKey32,
    jbyteArray jBaseNonce12,
    jint framePlaintextBytes,
    jint workerCount,
    jboolean zeroDeflate,
    jstring jStagingPartialPath,
    jstring jStagingFinalPath,
    jint destFd,
    jboolean ownsDestFd,
    jobjectArray jStableIds,
    jobjectArray jTitles,
    jobjectArray jArtists,
    jobjectArray jAlbums,
    jobjectArray jArtworkUris,
    jintArray jDurationsMs,
    jbooleanArray jExplicits,
    jobjectArray jArtistIds,
    jbooleanArray jHasAudio,
    jobjectArray jContainers,
    jobjectArray jFileNames,
    jobjectArray jSourcePaths,
    jintArray jSourceFds,
    jlongArray jExpectedBytes,
    jobject progressListener
) {
    jclass resultCls = env->FindClass("com/music/spotui/data/export/NativeNovaAc$NativeExportResult");
    jmethodID resultCtor = env->GetMethodID(
        resultCls,
        "<init>",
        "(ZJJIIJLjava/lang/String;Ljava/lang/String;Ljava/lang/String;IJ)V"
    );

    auto makeErrorResult = [&](const char* code, const std::string& msg) -> jobject {
        jstring jCode = env->NewStringUTF(code);
        jstring jMsg = stdStringToJString(env, msg);
        jstring jSha = env->NewStringUTF("");
        jobject obj = env->NewObject(
            resultCls, resultCtor,
            JNI_FALSE, 0LL, 0LL, 0, 0, 0LL, jSha, jCode, jMsg, 0, 0LL
        );
        env->DeleteLocalRef(jCode);
        env->DeleteLocalRef(jMsg);
        env->DeleteLocalRef(jSha);
        return obj;
    };

    novaac::PipelineControl ownedCtrl;
    auto* ctrl = (controlHandle != 0L)
                     ? reinterpret_cast<novaac::PipelineControl*>(controlHandle)
                     : &ownedCtrl;

    novaac::ExportConfig cfg;
    cfg.collectionName = jstringToStdString(env, jCollectionName);
    cfg.sourceType = jstringToStdString(env, jSourceType);
    cfg.createdAt = jstringToStdString(env, jCreatedAt);
    cfg.headerBytes = jbyteArrayToVector(env, jHeaderBytes);
    cfg.rawKey = jbyteArrayToVector(env, jRawKey32);
    cfg.baseNonce = jbyteArrayToVector(env, jBaseNonce12);
    cfg.framePlaintextBytes = static_cast<uint32_t>(std::max(1, static_cast<int>(framePlaintextBytes)));
    cfg.workerCount = static_cast<uint32_t>(std::max(1, static_cast<int>(workerCount)));
    cfg.zeroDeflateAudio = (zeroDeflate == JNI_TRUE);
    cfg.stagingPartialPath = jstringToStdString(env, jStagingPartialPath);
    cfg.stagingFinalPath = jstringToStdString(env, jStagingFinalPath);
    cfg.destFd = static_cast<int32_t>(destFd);
    cfg.ownsDestFd = (ownsDestFd == JNI_TRUE);

    const jsize count = (jStableIds != nullptr) ? env->GetArrayLength(jStableIds) : 0;
    std::vector<std::string> stableIds = jstringArrayToVector(env, jStableIds);
    std::vector<std::string> titles = jstringArrayToVector(env, jTitles);
    std::vector<std::string> artists = jstringArrayToVector(env, jArtists);
    std::vector<std::string> albums = jstringArrayToVector(env, jAlbums);
    std::vector<std::string> artworks = jstringArrayToVector(env, jArtworkUris);
    std::vector<std::string> artistIds = jstringArrayToVector(env, jArtistIds);
    std::vector<std::string> containers = jstringArrayToVector(env, jContainers);
    std::vector<std::string> fileNames = jstringArrayToVector(env, jFileNames);
    std::vector<std::string> sourcePaths = jstringArrayToVector(env, jSourcePaths);

    std::vector<jint> durations(static_cast<size_t>(count), 0);
    if (jDurationsMs != nullptr && count > 0) env->GetIntArrayRegion(jDurationsMs, 0, count, durations.data());
    std::vector<jboolean> explicits(static_cast<size_t>(count), JNI_FALSE);
    if (jExplicits != nullptr && count > 0) env->GetBooleanArrayRegion(jExplicits, 0, count, explicits.data());
    std::vector<jboolean> hasAudio(static_cast<size_t>(count), JNI_FALSE);
    if (jHasAudio != nullptr && count > 0) env->GetBooleanArrayRegion(jHasAudio, 0, count, hasAudio.data());
    std::vector<jint> sourceFds(static_cast<size_t>(count), -1);
    if (jSourceFds != nullptr && count > 0) env->GetIntArrayRegion(jSourceFds, 0, count, sourceFds.data());
    std::vector<jlong> expectedBytes(static_cast<size_t>(count), 0L);
    if (jExpectedBytes != nullptr && count > 0) env->GetLongArrayRegion(jExpectedBytes, 0, count, expectedBytes.data());

    std::vector<novaac::TrackSpec> tracks(static_cast<size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        size_t u = static_cast<size_t>(i);
        tracks[u].stableId = (u < stableIds.size()) ? stableIds[u] : "";
        tracks[u].title = (u < titles.size()) ? titles[u] : "";
        tracks[u].artist = (u < artists.size()) ? artists[u] : "";
        tracks[u].album = (u < albums.size()) ? albums[u] : "";
        tracks[u].artworkUri = (u < artworks.size()) ? artworks[u] : "";
        tracks[u].durationMs = durations[u];
        tracks[u].isExplicit = (explicits[u] == JNI_TRUE);
        tracks[u].artistIds = (u < artistIds.size()) ? artistIds[u] : "";
        tracks[u].hasAudio = (hasAudio[u] == JNI_TRUE);
        tracks[u].audioContainer = (u < containers.size()) ? containers[u] : "m4a";
        tracks[u].audioFileName = (u < fileNames.size()) ? fileNames[u] : "";
        tracks[u].sourcePath = (u < sourcePaths.size()) ? sourcePaths[u] : "";
        tracks[u].sourceFd = sourceFds[u];
        tracks[u].expectedBytes = expectedBytes[u];
    }

    jmethodID onProgressMid = nullptr;
    if (progressListener != nullptr) {
        jclass listenerCls = env->GetObjectClass(progressListener);
        onProgressMid = env->GetMethodID(listenerCls, "onNativeProgress", "(IIIJJJJIIJ)V");
        env->DeleteLocalRef(listenerCls);
    }

    novaac::ProgressCallback progressCb;
    if (progressListener != nullptr && onProgressMid != nullptr) {
        progressCb = [&](novaac::NativeStage stage, int32_t trackIndex, int32_t totalTracks,
                         int64_t curBytes, int64_t curTotal, int64_t srcProc, int64_t archWritten,
                         int32_t incCount, int32_t skipCount, int64_t bps) {
            if (env->ExceptionCheck()) return;
            env->CallVoidMethod(
                progressListener,
                onProgressMid,
                static_cast<jint>(stage),
                static_cast<jint>(trackIndex),
                static_cast<jint>(totalTracks),
                static_cast<jlong>(curBytes),
                static_cast<jlong>(curTotal),
                static_cast<jlong>(srcProc),
                static_cast<jlong>(archWritten),
                static_cast<jint>(incCount),
                static_cast<jint>(skipCount),
                static_cast<jlong>(bps)
            );
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
        };
    }

    novaac::ExportOutcome out = novaac::runNativeExport(cfg, tracks, *ctrl, progressCb);

    if (!cfg.rawKey.empty()) {
        mbedtls_platform_zeroize(cfg.rawKey.data(), cfg.rawKey.size());
    }

    if (!out.success) {
        return makeErrorResult(novaac::failureCodeName(out.failure.code), out.failure.format());
    }

    jstring jSha = stdStringToJString(env, out.archiveSha256Hex);
    jstring jCode = env->NewStringUTF("NONE");
    jstring jMsg = env->NewStringUTF("");
    jobject resObj = env->NewObject(
        resultCls,
        resultCtor,
        JNI_TRUE,
        static_cast<jlong>(out.archiveBytesWritten),
        static_cast<jlong>(out.sourceBytesCopied),
        static_cast<jint>(out.includedAudioTrackCount),
        static_cast<jint>(out.skippedAudioTrackCount),
        static_cast<jlong>(out.framesWritten),
        jSha,
        jCode,
        jMsg,
        static_cast<jint>(out.poolStats.highWaterMark),
        static_cast<jlong>(out.poolStats.bytesAllocated)
    );
    env->DeleteLocalRef(jSha);
    env->DeleteLocalRef(jCode);
    env->DeleteLocalRef(jMsg);
    return resObj;
}

JNIEXPORT jobject JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeVerifyArchive(
    JNIEnv* env,
    jobject,
    jlong controlHandle,
    jstring jArchivePath,
    jint archiveFd,
    jbyteArray jRawKey32,
    jint workerCount,
    jboolean deepVerify
) {
    jclass cls = env->FindClass("com/music/spotui/data/export/NativeNovaAc$NativeVerifyResult");
    jmethodID ctor = env->GetMethodID(
        cls,
        "<init>",
        "(ZJJJIIJLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"
    );

    novaac::PipelineControl ownedCtrl;
    auto* ctrl = (controlHandle != 0L)
                     ? reinterpret_cast<novaac::PipelineControl*>(controlHandle)
                     : &ownedCtrl;

    novaac::VerifyConfig cfg;
    cfg.archivePath = jstringToStdString(env, jArchivePath);
    cfg.archiveFd = static_cast<int32_t>(archiveFd);
    cfg.rawKey = jbyteArrayToVector(env, jRawKey32);
    cfg.workerCount = static_cast<uint32_t>(std::max(1, static_cast<int>(workerCount)));
    cfg.deepVerifyBytecodeAndAudio = (deepVerify == JNI_TRUE);

    novaac::VerifyOutcome out = novaac::runNativeVerify(cfg, *ctrl);
    if (!cfg.rawKey.empty()) mbedtls_platform_zeroize(cfg.rawKey.data(), cfg.rawKey.size());

    jstring jSha = stdStringToJString(env, out.archiveSha256Hex);
    jstring jCode = env->NewStringUTF(novaac::failureCodeName(out.failure.code));
    jstring jMsg = stdStringToJString(env, out.failure.format());

    jobject obj = env->NewObject(
        cls,
        ctor,
        out.success ? JNI_TRUE : JNI_FALSE,
        static_cast<jlong>(out.totalFrames),
        static_cast<jlong>(out.totalPlaintextBytes),
        static_cast<jlong>(out.totalCiphertextBytes),
        static_cast<jint>(out.verifiedTrackCount),
        static_cast<jint>(out.verifiedAudioTrackCount),
        static_cast<jlong>(out.verifiedAudioBytes),
        jSha,
        jCode,
        jMsg
    );
    env->DeleteLocalRef(jSha);
    env->DeleteLocalRef(jCode);
    env->DeleteLocalRef(jMsg);
    return obj;
}

JNIEXPORT jobject JNICALL
Java_com_music_spotui_data_export_NativeNovaAc_nativeDecryptImportArchive(
    JNIEnv* env,
    jobject,
    jlong controlHandle,
    jstring jArchivePath,
    jint archiveFd,
    jstring jOutputAudioDir,
    jbyteArray jRawKey32,
    jint workerCount
) {
    jclass resCls = env->FindClass("com/music/spotui/data/export/NativeNovaAc$NativeDecryptResult");
    jclass trkCls = env->FindClass("com/music/spotui/data/export/NativeNovaAc$NativeRestoredTrack");
    jmethodID resCtor = env->GetMethodID(
        resCls,
        "<init>",
        "(ZLjava/lang/String;Ljava/lang/String;IJ[Lcom/music/spotui/data/export/NativeNovaAc$NativeRestoredTrack;Ljava/lang/String;Ljava/lang/String;)V"
    );
    jmethodID trkCtor = env->GetMethodID(
        trkCls,
        "<init>",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;IZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;J)V"
    );

    novaac::PipelineControl ownedCtrl;
    auto* ctrl = (controlHandle != 0L)
                     ? reinterpret_cast<novaac::PipelineControl*>(controlHandle)
                     : &ownedCtrl;

    novaac::DecryptImportConfig cfg;
    cfg.archivePath = jstringToStdString(env, jArchivePath);
    cfg.archiveFd = static_cast<int32_t>(archiveFd);
    cfg.outputAudioDir = jstringToStdString(env, jOutputAudioDir);
    cfg.rawKey = jbyteArrayToVector(env, jRawKey32);
    cfg.workerCount = static_cast<uint32_t>(std::max(1, static_cast<int>(workerCount)));

    novaac::DecryptImportOutcome out = novaac::runNativeDecryptImport(cfg, *ctrl);
    if (!cfg.rawKey.empty()) mbedtls_platform_zeroize(cfg.rawKey.data(), cfg.rawKey.size());

    jobjectArray jTracks = env->NewObjectArray(static_cast<jsize>(out.tracks.size()), trkCls, nullptr);
    for (size_t i = 0; i < out.tracks.size(); ++i) {
        const auto& t = out.tracks[i];
        jstring s1 = stdStringToJString(env, t.stableId);
        jstring s2 = stdStringToJString(env, t.title);
        jstring s3 = stdStringToJString(env, t.artist);
        jstring s4 = stdStringToJString(env, t.album);
        jstring s5 = stdStringToJString(env, t.artworkUri);
        jstring s6 = stdStringToJString(env, t.artistIds);
        jstring s7 = stdStringToJString(env, t.audioContainer);
        jstring s8 = stdStringToJString(env, t.audioFileName);
        jstring s9 = stdStringToJString(env, t.audioSha256);
        jstring s10 = stdStringToJString(env, t.restoredAudioPath);
        jobject trObj = env->NewObject(
            trkCls, trkCtor,
            s1, s2, s3, s4, s5,
            static_cast<jint>(t.durationMs),
            t.isExplicit ? JNI_TRUE : JNI_FALSE,
            s6, s7, s8, s9, s10,
            static_cast<jlong>(t.restoredAudioBytes)
        );
        env->SetObjectArrayElement(jTracks, static_cast<jsize>(i), trObj);
        env->DeleteLocalRef(trObj);
        env->DeleteLocalRef(s1);
        env->DeleteLocalRef(s2);
        env->DeleteLocalRef(s3);
        env->DeleteLocalRef(s4);
        env->DeleteLocalRef(s5);
        env->DeleteLocalRef(s6);
        env->DeleteLocalRef(s7);
        env->DeleteLocalRef(s8);
        env->DeleteLocalRef(s9);
        env->DeleteLocalRef(s10);
    }

    jstring jCol = stdStringToJString(env, out.collectionName);
    jstring jSrc = stdStringToJString(env, out.sourceType);
    jstring jCode = env->NewStringUTF(novaac::failureCodeName(out.failure.code));
    jstring jMsg = stdStringToJString(env, out.failure.format());

    jobject res = env->NewObject(
        resCls, resCtor,
        out.success ? JNI_TRUE : JNI_FALSE,
        jCol, jSrc,
        static_cast<jint>(out.importedAudioFileCount),
        static_cast<jlong>(out.totalFrames),
        jTracks,
        jCode, jMsg
    );
    env->DeleteLocalRef(jTracks);
    env->DeleteLocalRef(jCol);
    env->DeleteLocalRef(jSrc);
    env->DeleteLocalRef(jCode);
    env->DeleteLocalRef(jMsg);
    return res;
}

}  // extern "C"
