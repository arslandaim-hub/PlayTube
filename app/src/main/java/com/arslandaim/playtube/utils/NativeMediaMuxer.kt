/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer

/**
 * Zero-bloat native DASH video + audio muxer backed by Android's C++ [MediaExtractor] and
 * [MediaMuxer] with direct [ByteBuffer]s, dynamic capacity sizing, and PTS normalization.
 */
class NativeMediaMuxer {

    companion object {
        private const val DEFAULT_VIDEO_BUFFER_BYTES = 1 * 1024 * 1024  // 1 MB initial
        private const val MIN_VIDEO_BUFFER_BYTES = 256 * 1024           // 256 KB floor
        private const val MAX_VIDEO_BUFFER_BYTES = 16 * 1024 * 1024     // 16 MB ceiling (4K/8K keyframes)

        private const val DEFAULT_AUDIO_BUFFER_BYTES = 256 * 1024       // 256 KB initial
        private const val MIN_AUDIO_BUFFER_BYTES = 64 * 1024            // 64 KB floor
        private const val MAX_AUDIO_BUFFER_BYTES = 2 * 1024 * 1024      // 2 MB ceiling
    }

    @Throws(Exception::class)
    fun mux(videoFile: File, audioFile: File, outputFile: File) {
        PTLog.d("NativeMediaMuxer", "Starting interleaved muxing: video=${videoFile.name}, audio=${audioFile.name}")

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        var videoFis: FileInputStream? = null
        var audioFis: FileInputStream? = null

        try {
            videoFis = FileInputStream(videoFile)
            audioFis = FileInputStream(audioFile)
            videoExtractor.setDataSource(videoFis.fd)
            audioExtractor.setDataSource(audioFis.fd)

            val outputFormat = if (outputFile.extension.equals("webm", true)) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }

            muxer = MediaMuxer(outputFile.absolutePath, outputFormat)

            var videoTrackIndex = -1
            var videoMaxInputSize = DEFAULT_VIDEO_BUFFER_BYTES
            for (i in 0 until videoExtractor.trackCount) {
                val format = videoExtractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    videoExtractor.selectTrack(i)
                    videoTrackIndex = muxer.addTrack(format)
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        val hinted = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                        if (hinted > 0) {
                            videoMaxInputSize = hinted.coerceIn(MIN_VIDEO_BUFFER_BYTES, MAX_VIDEO_BUFFER_BYTES)
                        }
                    }
                    break
                }
            }

            var audioTrackIndex = -1
            var audioMaxInputSize = DEFAULT_AUDIO_BUFFER_BYTES
            for (i in 0 until audioExtractor.trackCount) {
                val format = audioExtractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioExtractor.selectTrack(i)
                    audioTrackIndex = muxer.addTrack(format)
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        val hinted = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                        if (hinted > 0) {
                            audioMaxInputSize = hinted.coerceIn(MIN_AUDIO_BUFFER_BYTES, MAX_AUDIO_BUFFER_BYTES)
                        }
                    }
                    break
                }
            }

            if (videoTrackIndex == -1 || audioTrackIndex == -1) {
                throw Exception("Required tracks missing: video=$videoTrackIndex, audio=$audioTrackIndex")
            }

            muxer.start()
            muxerStarted = true

            // Seek to start and calculate offsets for timestamp normalization
            videoExtractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            audioExtractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val videoStartOffset = videoExtractor.sampleTime.coerceAtLeast(0L)
            val audioStartOffset = audioExtractor.sampleTime.coerceAtLeast(0L)

            var videoBuffer = ByteBuffer.allocateDirect(videoMaxInputSize)
            var audioBuffer = ByteBuffer.allocateDirect(audioMaxInputSize)
            val bufferInfo = MediaCodec.BufferInfo()

            var videoDone = false
            var audioDone = false
            var lastAudioPtsUs = -1L
            var sampleCount = 0

            // Unified loop to interleave video and audio samples chronologically
            while (!videoDone || !audioDone) {
                if ((sampleCount++ and 0xFF) == 0 && Thread.currentThread().isInterrupted) {
                    throw InterruptedException("Muxing interrupted")
                }

                val videoTime = if (!videoDone) videoExtractor.sampleTime else Long.MAX_VALUE
                val audioTime = if (!audioDone) audioExtractor.sampleTime else Long.MAX_VALUE

                if (!videoDone && (audioDone || videoTime <= audioTime)) {
                    val (sampleSize, resizedBuffer) = readSampleWithResize(
                        extractor = videoExtractor,
                        currentBuffer = videoBuffer,
                        maxCapacity = MAX_VIDEO_BUFFER_BYTES
                    )
                    videoBuffer = resizedBuffer

                    if (sampleSize < 0) {
                        videoDone = true
                    } else if (sampleSize > 0) {
                        bufferInfo.size = sampleSize
                        bufferInfo.offset = 0
                        bufferInfo.presentationTimeUs = (videoTime - videoStartOffset).coerceAtLeast(0L)
                        bufferInfo.flags = if ((videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer.writeSampleData(videoTrackIndex, videoBuffer, bufferInfo)
                        videoExtractor.advance()
                    } else {
                        videoExtractor.advance()
                    }
                } else if (!audioDone) {
                    val (sampleSize, resizedBuffer) = readSampleWithResize(
                        extractor = audioExtractor,
                        currentBuffer = audioBuffer,
                        maxCapacity = MAX_AUDIO_BUFFER_BYTES
                    )
                    audioBuffer = resizedBuffer

                    if (sampleSize < 0) {
                        audioDone = true
                    } else if (sampleSize > 0) {
                        val rawPts = (audioTime - audioStartOffset).coerceAtLeast(0L)
                        val normalizedPts = if (lastAudioPtsUs >= 0L && rawPts <= lastAudioPtsUs) {
                            lastAudioPtsUs + 1L
                        } else {
                            rawPts
                        }
                        lastAudioPtsUs = normalizedPts

                        bufferInfo.size = sampleSize
                        bufferInfo.offset = 0
                        bufferInfo.presentationTimeUs = normalizedPts
                        bufferInfo.flags = if ((audioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer.writeSampleData(audioTrackIndex, audioBuffer, bufferInfo)
                        audioExtractor.advance()
                    } else {
                        audioExtractor.advance()
                    }
                }
            }

            PTLog.d("NativeMediaMuxer", "Muxing successful: ${outputFile.length()} bytes")
        } catch (e: Exception) {
            PTLog.e("NativeMediaMuxer", "Muxing failed", e)
            throw e
        } finally {
            if (muxerStarted) {
                try { muxer?.stop() } catch (_: Exception) {}
            }
            try { muxer?.release() } catch (_: Exception) {}
            try { videoExtractor.release() } catch (_: Exception) {}
            try { audioExtractor.release() } catch (_: Exception) {}
            try { videoFis?.close() } catch (_: Exception) {}
            try { audioFis?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Reads the current sample into [currentBuffer], dynamically doubling the direct buffer up to
     * [maxCapacity] if an unexpectedly large keyframe exceeds the initial allocation.
     */
    private fun readSampleWithResize(
        extractor: MediaExtractor,
        currentBuffer: ByteBuffer,
        maxCapacity: Int
    ): Pair<Int, ByteBuffer> {
        var buffer = currentBuffer
        while (true) {
            try {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                return size to buffer
            } catch (e: IllegalArgumentException) {
                val nextCapacity = (buffer.capacity() * 2).coerceAtMost(maxCapacity)
                if (nextCapacity <= buffer.capacity()) throw e
                PTLog.w("NativeMediaMuxer", "Growing mux buffer from ${buffer.capacity()} to $nextCapacity bytes")
                buffer = ByteBuffer.allocateDirect(nextCapacity)
            }
        }
    }
}
