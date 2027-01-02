/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.model

import org.junit.Assert.*
import org.junit.Test

class StreamBundleTest {

    @Test
    fun `isExpired returns false for newly created bundle`() {
        val bundle = createBundle(System.currentTimeMillis())
        assertFalse(bundle.isExpired())
    }

    @Test
    fun `isExpired returns true for old bundle`() {
        // 6 hours ago
        val sixHoursAgo = System.currentTimeMillis() - (6 * 60 * 60 * 1000)
        val bundle = createBundle(sixHoursAgo)
        assertTrue(bundle.isExpired())
    }

    @Test
    fun `isExpired returns false for bundle near expiry threshold`() {
        // 5 hours ago (threshold is 5.5)
        val fiveHoursAgo = System.currentTimeMillis() - (5 * 60 * 60 * 1000)
        val bundle = createBundle(fiveHoursAgo)
        assertFalse(bundle.isExpired())
    }

    @Test
    fun `mergeEnrichedMetadata preserves active streams and merges secondary metadata`() {
        val fastStream = StreamItem(
            url = "https://fast.googlevideo.com/videoplayback?itag=136",
            quality = "720p",
            format = "mp4",
            isAdaptive = true,
            clientUserAgent = "IOS_PRODUCER_UA"
        )
        val fastAudio = StreamItem(
            url = "https://fast.googlevideo.com/videoplayback?itag=140",
            quality = "128kbps",
            format = "m4a",
            isAdaptive = true,
            clientUserAgent = "IOS_PRODUCER_UA"
        )
        val fastBundle = StreamBundle(
            videoStreams = listOf(fastStream),
            audioStreams = listOf(fastAudio),
            title = "Fast Title",
            uploaderName = "Fast Channel",
            uploaderUrl = "https://youtube.com/channel/UC123",
            uploaderThumbnailUrl = null,
            description = "Short desc",
            viewCount = 100L,
            uploadDate = null,
            thumbnailUrl = "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            bestAudioStreamUrl = fastAudio.url,
            lowBitrateAudioStreamUrl = fastAudio.url,
            clientUserAgent = "IOS_PRODUCER_UA",
            durationMs = 180_000L,
            dashVideoStreams = listOf(fastStream),
            isMetadataEnriched = false
        )

        val related = listOf(
            VideoItem(
                id = "rel1",
                title = "Related Video",
                thumbnailUrl = "https://i.ytimg.com/vi/rel1/hqdefault.jpg",
                uploaderName = "Other Channel",
                uploaderUrl = null,
                viewCount = 500L,
                uploadDate = "1 day ago",
                duration = 120L
            )
        )
        val enrichedStream = StreamItem(
            url = "https://visionos.googlevideo.com/videoplayback?itag=247",
            quality = "720p",
            format = "webm",
            isAdaptive = true
        )
        val enrichedBundle = StreamBundle(
            videoStreams = listOf(enrichedStream),
            audioStreams = emptyList(),
            title = "Full Title",
            uploaderName = "Full Channel",
            uploaderUrl = "https://youtube.com/channel/UC123",
            uploaderThumbnailUrl = "https://yt3.ggpht.com/avatar.jpg",
            uploaderSubscriberCount = 42_000L,
            description = "Full detailed description",
            viewCount = 105L,
            likeCount = 99L,
            uploadDate = "2026-01-01",
            thumbnailUrl = "https://i.ytimg.com/vi/abc/maxresdefault.jpg",
            relatedVideos = related,
            subtitles = listOf(SubtitleItem(url = "https://sub.url", languageTag = "en", format = "vtt", name = "English")),
            category = "Tech",
            tags = listOf("android", "compose"),
            isMetadataEnriched = true
        )

        val merged = fastBundle.mergeEnrichedMetadata(enrichedBundle)

        // Active playback streams & client UA MUST stay intact so ExoPlayer never resets
        assertEquals(listOf(fastStream), merged.videoStreams)
        assertEquals(listOf(fastStream), merged.dashVideoStreams)
        assertEquals(listOf(fastAudio), merged.audioStreams)
        assertEquals(fastAudio.url, merged.bestAudioStreamUrl)
        assertEquals("IOS_PRODUCER_UA", merged.clientUserAgent)

        // Rich /next metadata MUST be merged
        assertTrue(merged.isMetadataEnriched)
        assertEquals("Full Title", merged.title)
        assertEquals("https://yt3.ggpht.com/avatar.jpg", merged.uploaderThumbnailUrl)
        assertEquals(42_000L, merged.uploaderSubscriberCount)
        assertEquals(99L, merged.likeCount)
        assertEquals("2026-01-01", merged.uploadDate)
        assertEquals("Full detailed description", merged.description)
        assertEquals(related, merged.relatedVideos)
        assertEquals(1, merged.subtitles.size)
        assertEquals("Tech", merged.category)
        assertEquals(listOf("android", "compose"), merged.tags)
    }

    private fun createBundle(extractedAt: Long): StreamBundle {
        return StreamBundle(
            videoStreams = emptyList(),
            audioStreams = emptyList(),
            title = "Test",
            uploaderName = "Uploader",
            uploaderUrl = null,
            uploaderThumbnailUrl = null,
            description = null,
            viewCount = 0,
            uploadDate = null,
            thumbnailUrl = null,
            extractedAt = extractedAt
        )
    }
}
