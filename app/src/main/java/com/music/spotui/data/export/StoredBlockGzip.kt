package com.music.spotui.data.export

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.CRC32

/**
 * Pure-Kotlin RFC 1952 (GZIP) + RFC 1951 (uncompressed DEFLATE `BTYPE=00` stored blocks) stream.
 *
 * Bypasses JNI zlib compression overhead completely for already-compressed audio formats (M4A,
 * FLAC, MP3, OPUS, WebM), reaching memory-copy speeds while emitting 100% standard GZIP members
 * readable by [java.util.zip.GZIPInputStream] and every desktop GZIP tool.
 *
 * Calling [finishMember] emits the current member's CRC32/ISIZE trailer so the next write
 * transparently begins a concatenated GZIP member. This preserves valid GZIP framing at every
 * track-boundary checkpoint.
 */
class StoredBlockGzipOutputStream(
    output: OutputStream,
    private val blockSize: Int = MAX_STORED_BLOCK_SIZE,
) : FilterOutputStream(output) {

    init {
        require(blockSize in 1024..MAX_STORED_BLOCK_SIZE) {
            "Stored DEFLATE block size must be within 1024..$MAX_STORED_BLOCK_SIZE"
        }
    }

    private val crc = CRC32()
    private val blockHeader = ByteArray(5)
    private val gzipHeader = byteArrayOf(
        0x1f.toByte(), // ID1
        0x8b.toByte(), // ID2
        0x08.toByte(), // CM = deflate
        0x00.toByte(), // FLG = 0
        0x00, 0x00, 0x00, 0x00, // MTIME = 0
        0x00.toByte(), // XFL = 0
        0x03.toByte(), // OS = Unix
    )
    private val trailer = ByteArray(8)
    private val pendingBlock = ByteArray(blockSize)
    private var pendingLength = 0
    private var memberInputBytes = 0L
    private var memberStarted = false
    private var closed = false

    private fun ensureMemberStarted() {
        if (!memberStarted) {
            out.write(gzipHeader)
            crc.reset()
            memberInputBytes = 0L
            pendingLength = 0
            memberStarted = true
        }
    }

    override fun write(b: Int) {
        check(!closed) { "StoredBlockGzipOutputStream is closed" }
        ensureMemberStarted()
        pendingBlock[pendingLength++] = b.toByte()
        if (pendingLength == pendingBlock.size) {
            emitStoredBlock(finalBlock = false)
        }
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check(!closed) { "StoredBlockGzipOutputStream is closed" }
        if (len <= 0) return
        ensureMemberStarted()
        var offset = off
        var remaining = len
        while (remaining > 0) {
            val space = pendingBlock.size - pendingLength
            val toCopy = minOf(remaining, space)
            System.arraycopy(b, offset, pendingBlock, pendingLength, toCopy)
            pendingLength += toCopy
            offset += toCopy
            remaining -= toCopy
            if (pendingLength == pendingBlock.size) {
                emitStoredBlock(finalBlock = false)
            }
        }
    }

    override fun flush() {
        if (closed) return
        if (memberStarted && pendingLength > 0) {
            emitStoredBlock(finalBlock = false)
        }
        out.flush()
    }

    /**
     * Completes the current GZIP member cleanly (BFINAL=1 + CRC32 + ISIZE) without closing the
     * underlying sink. Subsequent writes start a concatenated GZIP member.
     */
    fun finishMember() {
        if (closed || !memberStarted) return
        emitStoredBlock(finalBlock = true)
        writeLittleEndianInt(trailer, 0, crc.value.toInt())
        writeLittleEndianInt(trailer, 4, (memberInputBytes and 0xFFFFFFFFL).toInt())
        out.write(trailer, 0, 8)
        out.flush()
        memberStarted = false
        pendingLength = 0
        memberInputBytes = 0L
        crc.reset()
    }

    override fun close() {
        if (closed) return
        if (!memberStarted) {
            ensureMemberStarted()
        }
        finishMember()
        closed = true
        out.close()
    }

    private fun emitStoredBlock(finalBlock: Boolean) {
        val len = pendingLength
        val nlen = len xor 0xFFFF
        blockHeader[0] = if (finalBlock) 0x01.toByte() else 0x00.toByte() // BFINAL + BTYPE=00
        blockHeader[1] = (len and 0xFF).toByte()
        blockHeader[2] = ((len ushr 8) and 0xFF).toByte()
        blockHeader[3] = (nlen and 0xFF).toByte()
        blockHeader[4] = ((nlen ushr 8) and 0xFF).toByte()
        out.write(blockHeader, 0, 5)
        if (len > 0) {
            out.write(pendingBlock, 0, len)
            crc.update(pendingBlock, 0, len)
            memberInputBytes += len.toLong()
        }
        pendingLength = 0
    }

    private fun writeLittleEndianInt(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    companion object {
        const val MAX_STORED_BLOCK_SIZE = 65_535
    }
}
