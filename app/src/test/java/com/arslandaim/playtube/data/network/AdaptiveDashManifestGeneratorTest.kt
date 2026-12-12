/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveDashManifestGeneratorTest {

    private val generator = AdaptiveDashManifestGenerator()

    private fun dashVideo(
        height: Int,
        fps: Int = 30,
        codec: String = "vp9",
        mimeType: String = "video/webm",
        format: String = "webm",
        bitrate: Int = height * 2000,
        itag: Int = height,
        url: String = "https://rr1.googlevideo.com/videoplayback?itag=$itag&id=abc&mime=$mimeType",
        initStart: Int = 0,
        initEnd: Int = 217,
        indexStart: Int = 218,
        indexEnd: Int = 1024
    ): StreamItem {
        val label = if (fps >= 48) "${height}p60" else "${height}p"
        return StreamItem(
            url = url,
            quality = label,
            format = format,
            isAdaptive = true,
            bitrate = bitrate,
            width = (height * 16) / 9,
            height = height,
            fps = fps,
            codec = codec,
            mimeType = mimeType,
            itag = itag,
            initStart = initStart,
            initEnd = initEnd,
            indexStart = indexStart,
            indexEnd = indexEnd
        )
    }

    private fun dashAudio(
        url: String = "https://rr1.googlevideo.com/videoplayback?itag=251&id=abc",
        codec: String = "opus",
        mimeType: String = "audio/webm",
        format: String = "webm",
        bitrate: Int = 160_000,
        itag: Int = 251,
        initStart: Int = 0,
        initEnd: Int = 265,
        indexStart: Int = 266,
        indexEnd: Int = 890,
        languageTag: String? = "en"
    ): StreamItem {
        return StreamItem(
            url = url,
            quality = "${bitrate / 1000}kbps",
            format = format,
            isAdaptive = false,
            languageTag = languageTag,
            bitrate = bitrate,
            codec = codec,
            mimeType = mimeType,
            itag = itag,
            initStart = initStart,
            initEnd = initEnd,
            indexStart = indexStart,
            indexEnd = indexEnd
        )
    }

    private fun sampleBundle(
        dashVideoStreams: List<StreamItem>,
        audioStreams: List<StreamItem> = listOf(dashAudio()),
        durationMs: Long = 185_500L,
        isLive: Boolean = false,
        isUpcoming: Boolean = false
    ): StreamBundle {
        return StreamBundle(
            videoStreams = dashVideoStreams,
            audioStreams = audioStreams,
            bestAudioStreamUrl = audioStreams.firstOrNull()?.url,
            title = "Sample Video",
            description = "Description",
            uploaderName = "Uploader",
            uploaderUrl = "https://www.youtube.com/@Uploader",
            uploaderThumbnailUrl = null,
            thumbnailUrl = "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            viewCount = 1000L,
            uploadDate = "1 day ago",
            durationMs = durationMs,
            dashVideoStreams = dashVideoStreams,
            isLive = isLive,
            isUpcoming = isUpcoming
        )
    }

    @Test
    fun `canGenerateDashManifest returns true for valid multi-tier VOD bundle`() {
        val bundle = sampleBundle(
            dashVideoStreams = listOf(
                dashVideo(360),
                dashVideo(480),
                dashVideo(720),
                dashVideo(1080)
            )
        )

        assertTrue(generator.canGenerateDashManifest(bundle))
    }

    @Test
    fun `canGenerateDashManifest rejects live, upcoming, zero duration, single tier, and OTF streams`() {
        val validStreams = listOf(dashVideo(360), dashVideo(720))

        assertFalse(generator.canGenerateDashManifest(sampleBundle(validStreams, isLive = true)))
        assertFalse(generator.canGenerateDashManifest(sampleBundle(validStreams, isUpcoming = true)))
        assertFalse(generator.canGenerateDashManifest(sampleBundle(validStreams, durationMs = 0L)))
        assertFalse(generator.canGenerateDashManifest(sampleBundle(listOf(dashVideo(720)))))

        val otfStreams = listOf(
            dashVideo(360, url = "https://rr1.googlevideo.com/videoplayback?source=yt_otf&itag=243"),
            dashVideo(720, url = "https://rr1.googlevideo.com/videoplayback?source=yt_otf&itag=247")
        )
        assertFalse(generator.canGenerateDashManifest(sampleBundle(otfStreams)))

        val missingRanges = listOf(
            dashVideo(360, initStart = -1, initEnd = -1, indexStart = -1, indexEnd = -1),
            dashVideo(720, initStart = -1, initEnd = -1, indexStart = -1, indexEnd = -1)
        )
        assertFalse(generator.canGenerateDashManifest(sampleBundle(missingRanges)))
    }

    @Test
    fun `selectDashVideoStreams prefers uniform VP9 group over AV1 and deduplicates tiers`() {
        val streams = listOf(
            // AV1 group with 4 tiers
            dashVideo(360, codec = "av01.0.01M.08", mimeType = "video/mp4", format = "mp4", itag = 396),
            dashVideo(480, codec = "av01.0.04M.08", mimeType = "video/mp4", format = "mp4", itag = 397),
            dashVideo(720, codec = "av01.0.05M.08", mimeType = "video/mp4", format = "mp4", itag = 398),
            dashVideo(1080, codec = "av01.0.08M.08", mimeType = "video/mp4", format = "mp4", itag = 399),
            // VP9 group with 3 tiers + duplicate 720p at lower bitrate
            dashVideo(360, codec = "vp9", mimeType = "video/webm", format = "webm", bitrate = 400_000, itag = 243),
            dashVideo(720, codec = "vp9", mimeType = "video/webm", format = "webm", bitrate = 1_200_000, itag = 247),
            dashVideo(720, codec = "vp9", mimeType = "video/webm", format = "webm", bitrate = 1_800_000, itag = 2470),
            dashVideo(1080, codec = "vp9", mimeType = "video/webm", format = "webm", bitrate = 3_500_000, itag = 248)
        )

        val selected = generator.selectDashVideoStreams(sampleBundle(streams))

        assertEquals(3, selected.size)
        assertTrue(selected.all { it.codec == "vp9" && it.mimeType == "video/webm" })
        assertEquals(listOf(360, 720, 1080), selected.map { it.height })
        // Deduplicated 720p picks the higher-bitrate variant
        assertEquals(1_800_000, selected[1].bitrate)
    }

    @Test
    fun `buildManifestPlan emits standards-compliant MPD XML with exact byte ranges and XML escaping`() {
        val audio = dashAudio(
            url = "https://rr1.googlevideo.com/videoplayback?itag=251&clen=999&a=1&b=2",
            initStart = 0,
            initEnd = 265,
            indexStart = 266,
            indexEnd = 910,
            languageTag = "en"
        )
        val bundle = sampleBundle(
            dashVideoStreams = listOf(
                dashVideo(360, itag = 243, initStart = 0, initEnd = 200, indexStart = 201, indexEnd = 800),
                dashVideo(1080, itag = 248, initStart = 0, initEnd = 240, indexStart = 241, indexEnd = 1400)
            ),
            audioStreams = listOf(audio),
            durationMs = 123_450L
        )

        val plan = generator.buildManifestPlan(bundle)
        assertNotNull(plan)
        plan!!

        assertTrue(plan.includesAudio)
        assertEquals(2, plan.videoStreams.size)
        assertEquals(123_450L, plan.durationMs)

        val xml = plan.mpdXml
        assertTrue(xml.contains("""profiles="urn:mpeg:dash:profile:isoff-on-demand:2011""""))
        assertTrue(xml.contains("""mediaPresentationDuration="PT123.450S""""))
        assertTrue(xml.contains("""<AdaptationSet id="0" mimeType="video/webm" contentType="video" subsegmentAlignment="true" subsegmentStartsWithSAP="1">"""))
        assertTrue(xml.contains("""<SegmentBase indexRange="201-800">"""))
        assertTrue(xml.contains("""<Initialization range="0-200"/>"""))
        assertTrue(xml.contains("""<SegmentBase indexRange="241-1400">"""))
        assertTrue(xml.contains("""<Initialization range="0-240"/>"""))
        assertTrue(xml.contains("""<AdaptationSet id="1" mimeType="audio/webm" contentType="audio" lang="en" subsegmentAlignment="true">"""))
        assertTrue(xml.contains("""<SegmentBase indexRange="266-910">"""))
        assertTrue(xml.contains("""<Initialization range="0-265"/>"""))
        // Ampersands in URLs must be XML-escaped
        assertTrue(xml.contains("itag=251&amp;clen=999&amp;a=1&amp;b=2"))
    }

    @Test
    fun `selectDashAudioStream returns null when custom preferredAudioUrl lacks byte ranges`() {
        val rangedAudio = dashAudio(url = "https://rr1.googlevideo.com/audio_en")
        val unrangedCustomAudio = StreamItem(
            url = "https://rr1.googlevideo.com/audio_es",
            quality = "128kbps",
            format = "m4a",
            isAdaptive = false
        )
        val bundle = sampleBundle(
            dashVideoStreams = listOf(dashVideo(360), dashVideo(720)),
            audioStreams = listOf(rangedAudio, unrangedCustomAudio)
        )

        // Default selection picks ranged audio
        assertEquals(rangedAudio, generator.selectDashAudioStream(bundle))
        // Explicit custom audio without ranges returns null so PlaybackManager merges it externally
        assertNull(generator.selectDashAudioStream(bundle, preferredAudioUrl = unrangedCustomAudio.url))
    }
}
