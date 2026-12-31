/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class NewPipeSubscriptionParserTest {

    private fun parse(json: String, maxBytes: Int = NewPipeSubscriptionParser.MAX_JSON_BYTES): List<ParsedSubscription> {
        return NewPipeSubscriptionParser.parse(
            ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)),
            maxBytes = maxBytes
        )
    }

    @Test
    fun `parses official NewPipe JSON with UTF-8 BOM and skips non-YouTube services`() {
        val json = "\uFEFF" + """
            {
              "app_version": "0.27.4",
              "app_version_int": 1001,
              "subscriptions": [
                {
                  "service_id": 0,
                  "url": "https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw",
                  "name": "Google for Developers"
                },
                {
                  "service_id": 1,
                  "url": "https://soundcloud.com/example-artist",
                  "name": "SoundCloud Artist"
                },
                {
                  "service_id": 0,
                  "url": "http://m.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ/videos?sub_confirmation=1#top",
                  "name": "Marques Brownlee"
                },
                {
                  "service_id": 3,
                  "url": "https://peertube.example/channel/UCXuqSBlHAE6Xw-yeJA0Tunw",
                  "name": "PeerTube Channel"
                }
              ]
            }
        """.trimIndent()

        val parsed = parse(json)

        assertEquals(
            listOf(
                ParsedSubscription("UC_x5XG1OV2P6uZZ5FSM9Ttw", "Google for Developers"),
                ParsedSubscription("UCBJycsmduvYEL83R_U4JriQ", "Marques Brownlee")
            ),
            parsed
        )
    }

    @Test
    fun `deduplicates channels preserving order and upgrading blank title`() {
        val json = """
            {
              "app_version": "0.27.4",
              "subscriptions": [
                {
                  "service_id": 0,
                  "url": "https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw",
                  "name": ""
                },
                {
                  "service_id": 0,
                  "url": "https://www.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ",
                  "name": "MKBHD"
                },
                {
                  "service_id": 0,
                  "url": "https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw/",
                  "name": "Google Developers"
                },
                {
                  "service_id": 0,
                  "url": "https://www.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ",
                  "name": "Duplicate Title Ignored"
                }
              ]
            }
        """.trimIndent()

        val parsed = parse(json)

        assertEquals(
            listOf(
                ParsedSubscription("UC_x5XG1OV2P6uZZ5FSM9Ttw", "Google Developers"),
                ParsedSubscription("UCBJycsmduvYEL83R_U4JriQ", "MKBHD")
            ),
            parsed
        )
    }

    @Test
    fun `handles omitted service_id only for valid YouTube URLs`() {
        val json = """
            {
              "subscriptions": [
                {
                  "url": "https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw",
                  "name": "YouTube Without ServiceId"
                },
                {
                  "url": "https://example.com/channel/UCBJycsmduvYEL83R_U4JriQ",
                  "name": "Non-YouTube Host"
                },
                {
                  "url": "https://www.youtube.com/@handleOnly",
                  "name": "Handle URL"
                }
              ]
            }
        """.trimIndent()

        val parsed = parse(json)

        assertEquals(
            listOf(ParsedSubscription("UC_x5XG1OV2P6uZZ5FSM9Ttw", "YouTube Without ServiceId")),
            parsed
        )
    }

    @Test
    fun `returns empty list for valid empty export or export with only non-YouTube channels`() {
        val emptyExport = """{"app_version": "0.27.4", "app_version_int": 1001, "subscriptions": []}"""
        val soundCloudOnly = """
            {
              "app_version": "0.27.4",
              "subscriptions": [
                {"service_id": 1, "url": "https://soundcloud.com/artist", "name": "Artist"}
              ]
            }
        """.trimIndent()

        assertTrue(parse(emptyExport).isEmpty())
        assertTrue(parse(soundCloudOnly).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects YouTube Takeout watch-history JSON array`() {
        parse("""[{"title": "Watched Video", "titleUrl": "https://www.youtube.com/watch?v=dQw4w9WgXcQ"}]""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects PlayTube native backup JSON`() {
        val backup = """
            {
              "version": 3,
              "timestamp": 1700000000000,
              "history": [],
              "subscriptions": [
                {"channelId": "UC_x5XG1OV2P6uZZ5FSM9Ttw", "name": "Google Developers"}
              ],
              "preferences": {"isHistoryEnabled": true}
            }
        """.trimIndent()
        parse(backup)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects JSON object missing subscriptions array`() {
        parse("""{"app_version": "0.27.4", "other": []}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects empty input`() {
        parse("   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects oversized stream above configured limit`() {
        val oversized = """{"subscriptions":[{"service_id":0,"url":"https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw","name":"A"}]}"""
        parse(oversized, maxBytes = 32)
    }

    @Test
    fun `normalizes optional NewPipe database metadata safely`() {
        assertEquals(
            "https://yt3.googleusercontent.com/avatar.jpg",
            NewPipeSubscriptionParser.normalizeThumbnailUrl("  https://yt3.googleusercontent.com/avatar.jpg  ")
        )
        assertNull(NewPipeSubscriptionParser.normalizeThumbnailUrl(""))
        assertNull(NewPipeSubscriptionParser.normalizeThumbnailUrl("file:///local/path.png"))

        assertEquals(12345L, NewPipeSubscriptionParser.normalizeSubscriberCount(12345L))
        assertNull(NewPipeSubscriptionParser.normalizeSubscriberCount(-1L))
        assertNull(NewPipeSubscriptionParser.normalizeSubscriberCount(0L))
        assertNull(NewPipeSubscriptionParser.normalizeSubscriberCount(null))
    }
}
