/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import com.arslandaim.playtube.data.network.ChannelRssParser
import com.arslandaim.playtube.domain.model.VideoItem
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class ShortsDetectionTest {

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkObject(PTLog)
    }

    @Test
    fun `hasShortsHashtag matches exact Shorts hashtags without false positives`() {
        assertTrue(VideoUtils.hasShortsHashtag("Crazy trick #shorts"))
        assertTrue(VideoUtils.hasShortsHashtag("Behind the scenes #Short!"))
        assertTrue(VideoUtils.hasShortsHashtag("Quick tip #ytshorts #coding"))
        assertTrue(VideoUtils.hasShortsHashtag("Clip #YouTubeShorts"))

        assertFalse(VideoUtils.hasShortsHashtag("Award winning #shortfilm"))
        assertFalse(VideoUtils.hasShortsHashtag("Android Studio #shortcut guide"))
        assertFalse(VideoUtils.hasShortsHashtag("Sci-fi #shortstory narration"))
        assertFalse(VideoUtils.hasShortsHashtag("Regular video title without hashtags"))
    }

    @Test
    fun `isVerticalShortsThumbnailUrl detects YouTube vertical oar frames`() {
        assertTrue(VideoUtils.isVerticalShortsThumbnailUrl("https://i.ytimg.com/vi/abc12345678/oardefault.jpg"))
        assertTrue(VideoUtils.isVerticalShortsThumbnailUrl("https://i.ytimg.com/vi/abc12345678/oar2.jpg?sqp=-oaymwEdCJUDENAFSFWQAgHyq4qpAwwIARUAAIhCcAHAAQY="))
        assertFalse(VideoUtils.isVerticalShortsThumbnailUrl("https://i.ytimg.com/vi/abc12345678/hqdefault.jpg"))
    }

    @Test
    fun `isShort evaluates VideoItem and StreamInfoItem signals accurately`() {
        val regularShortClip = VideoItem(
            id = "clip_40_sec",
            title = "40 Second Camera Test",
            thumbnailUrl = "https://i.ytimg.com/vi/clip_40_sec/hqdefault.jpg",
            uploaderName = "Tech Channel",
            uploaderUrl = "https://www.youtube.com/channel/UC1234567890123456789012",
            viewCount = 500L,
            uploadDate = "1 hour ago",
            duration = 40L,
            isShort = false,
            isLive = false
        )
        assertFalse(VideoUtils.isShort(regularShortClip))

        val hashtagShort = regularShortClip.copy(title = "40 Second Camera Test #shorts")
        assertTrue(VideoUtils.isShort(hashtagShort))

        val liveWithHashtag = hashtagShort.copy(isLive = true, isShort = true)
        assertFalse(VideoUtils.isShort(liveWithHashtag))

        val portraitStreamItem = mockk<StreamInfoItem>(relaxed = true)
        every { portraitStreamItem.streamType } returns StreamType.VIDEO_STREAM
        every { portraitStreamItem.isShortFormContent } returns false
        every { portraitStreamItem.url } returns "https://www.youtube.com/watch?v=port1234567"
        every { portraitStreamItem.name } returns "Untagged 90s vertical upload"
        every { portraitStreamItem.duration } returns 90L
        every { portraitStreamItem.thumbnails } returns listOf(
            Image("https://i.ytimg.com/vi/port1234567/frame.jpg", 720, 405, Image.ResolutionLevel.MEDIUM)
        )
        assertTrue(VideoUtils.isShort(portraitStreamItem))
    }

    @Test
    fun `ChannelRssParser flags shorts from link href, description hashtag, and vertical thumbnail`() {
        val parser = ChannelRssParser(OkHttpClient())
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015"
                  xmlns:media="http://search.yahoo.com/mrss/"
                  xmlns="http://www.w3.org/2005/Atom">
              <title>Sample Channel</title>
              <entry>
                <yt:videoId>short_url_1</yt:videoId>
                <yt:channelId>UC_SAMPLE_CHANNEL</yt:channelId>
                <title>Clean Title Without Hashtag</title>
                <link rel="alternate" href="https://www.youtube.com/shorts/short_url_1"/>
                <author><name>Sample Channel</name></author>
                <published>2026-06-01T12:00:00+00:00</published>
                <media:group>
                  <media:thumbnail url="https://i.ytimg.com/vi/short_url_1/hqdefault.jpg" width="480" height="360"/>
                  <media:description>Plain description</media:description>
                  <media:community><media:statistics views="1200"/></media:community>
                </media:group>
              </entry>
              <entry>
                <yt:videoId>short_desc1</yt:videoId>
                <yt:channelId>UC_SAMPLE_CHANNEL</yt:channelId>
                <title>Watch Link But Hashtag In Description</title>
                <link rel="alternate" href="https://www.youtube.com/watch?v=short_desc1"/>
                <author><name>Sample Channel</name></author>
                <published>2026-06-01T11:00:00+00:00</published>
                <media:group>
                  <media:thumbnail url="https://i.ytimg.com/vi/short_desc1/hqdefault.jpg" width="480" height="360"/>
                  <media:description>Subscribe for more! #YouTubeShorts</media:description>
                  <media:community><media:statistics views="2400"/></media:community>
                </media:group>
              </entry>
              <entry>
                <yt:videoId>short_vert1</yt:videoId>
                <yt:channelId>UC_SAMPLE_CHANNEL</yt:channelId>
                <title>Portrait Thumbnail Upload</title>
                <link rel="alternate" href="https://www.youtube.com/watch?v=short_vert1"/>
                <author><name>Sample Channel</name></author>
                <published>2026-06-01T10:00:00+00:00</published>
                <media:group>
                  <media:thumbnail url="https://i.ytimg.com/vi/short_vert1/oardefault.jpg" width="405" height="720"/>
                  <media:description>No hashtags here</media:description>
                  <media:community><media:statistics views="3600"/></media:community>
                </media:group>
              </entry>
              <entry>
                <yt:videoId>regular_vid</yt:videoId>
                <yt:channelId>UC_SAMPLE_CHANNEL</yt:channelId>
                <title>Full Documentary &amp; #shortfilm Showcase</title>
                <link rel="alternate" href="https://www.youtube.com/watch?v=regular_vid"/>
                <author><name>Sample Channel</name></author>
                <published>2026-06-01T09:00:00+00:00</published>
                <media:group>
                  <media:thumbnail url="https://i.ytimg.com/vi/regular_vid/hqdefault.jpg" width="480" height="360"/>
                  <media:description>An indie #shortfilm discussion</media:description>
                  <media:community><media:statistics views="9800"/></media:community>
                </media:group>
              </entry>
            </feed>
        """.trimIndent()

        val parsed = parser.parseFeedXml(xml, "UC_SAMPLE_CHANNEL")
        assertEquals(4, parsed.size)
        val byId = parsed.associateBy { it.id }

        assertTrue(byId.getValue("short_url_1").isShort)
        assertTrue(byId.getValue("short_desc1").isShort)
        assertTrue(byId.getValue("short_vert1").isShort)
        assertFalse(byId.getValue("regular_vid").isShort)
    }
}
