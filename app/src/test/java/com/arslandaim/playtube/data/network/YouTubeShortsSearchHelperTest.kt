/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.domain.model.DurationFilter
import com.arslandaim.playtube.domain.model.SearchSort
import com.arslandaim.playtube.domain.model.UploadDateFilter
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeShortsSearchHelperTest {

    private val helper = YouTubeShortsSearchHelper(mockk(relaxed = true))

    @Test
    fun `encodeSearchParams produces canonical YouTube sp filter tokens`() {
        assertNull(
            helper.encodeSearchParams(
                sort = SearchSort.RELEVANCE,
                uploadDate = UploadDateFilter.ALL,
                duration = DurationFilter.ALL,
                videoOnly = false
            )
        )
        assertEquals(
            "EgQQARgB",
            helper.encodeSearchParams(
                sort = SearchSort.RELEVANCE,
                uploadDate = UploadDateFilter.ALL,
                duration = DurationFilter.SHORT,
                videoOnly = true
            )
        )
        assertEquals(
            "CAISBBABGAE=",
            helper.encodeSearchParams(
                sort = SearchSort.UPLOAD_DATE,
                uploadDate = UploadDateFilter.ALL,
                duration = DurationFilter.SHORT,
                videoOnly = true
            )
        )
    }

    @Test
    fun `parseSearchResponse extracts gridShelfViewModel shortsLockupViewModel items and skips livestreams`() {
        val sampleJson = """
            {
              "contents": {
                "twoColumnSearchResultsRenderer": {
                  "primaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "itemSectionRenderer": {
                            "contents": [
                              {
                                "gridShelfViewModel": {
                                  "header": {
                                    "sectionHeaderViewModel": {
                                      "headline": { "content": "Shorts" }
                                    }
                                  },
                                  "contents": [
                                    {
                                      "shortsLockupViewModel": {
                                        "entityId": "shorts-shelf-item-AbCdEf12345",
                                        "overlayMetadata": {
                                          "primaryText": { "content": "Cool Robotics Demo" },
                                          "secondaryText": { "content": "1.4M views" }
                                        },
                                        "thumbnail": {
                                          "sources": [
                                            { "url": "https://i.ytimg.com/vi/AbCdEf12345/oar2.jpg", "width": 720, "height": 1280 }
                                          ]
                                        },
                                        "onTap": {
                                          "innertubeCommand": {
                                            "reelWatchEndpoint": { "videoId": "AbCdEf12345" }
                                          }
                                        }
                                      }
                                    }
                                  ]
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "LiveVid9999",
                                  "title": { "runs": [{ "text": "24/7 Live Radio" }] },
                                  "badges": [
                                    { "metadataBadgeRenderer": { "style": "BADGE_STYLE_TYPE_LIVE_NOW" } }
                                  ]
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "VidShrt6789",
                                  "title": { "runs": [{ "text": "Quick Coding Tip" }] },
                                  "lengthText": { "simpleText": "0:42" },
                                  "viewCountText": { "simpleText": "85K views" },
                                  "ownerText": { "runs": [{ "text": "DevChannel" }] },
                                  "navigationEndpoint": {
                                    "reelWatchEndpoint": { "videoId": "VidShrt6789" }
                                  }
                                }
                              }
                            ]
                          }
                        },
                        {
                          "continuationItemRenderer": {
                            "continuationEndpoint": {
                              "continuationCommand": {
                                "token": "NEXT_CONT_TOKEN_123"
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val parsed = helper.parseSearchResponse(sampleJson)
        assertEquals(2, parsed.items.size)

        val lockupShort = parsed.items[0]
        assertEquals("AbCdEf12345", lockupShort.id)
        assertEquals("Cool Robotics Demo", lockupShort.title)
        assertEquals(1_400_000L, lockupShort.viewCount)
        assertEquals("https://i.ytimg.com/vi/AbCdEf12345/oar2.jpg", lockupShort.thumbnailUrl)
        assertEquals(-1L, lockupShort.duration)
        assertTrue(lockupShort.isShort)
        assertFalse(lockupShort.isLive)

        val videoShort = parsed.items[1]
        assertEquals("VidShrt6789", videoShort.id)
        assertEquals(42L, videoShort.duration)
        assertEquals(85_000L, videoShort.viewCount)
        assertEquals("DevChannel", videoShort.uploaderName)
        assertTrue(videoShort.isShort)

        assertFalse("Livestreams must never be returned", parsed.items.any { it.id == "LiveVid9999" })
        assertNotNull(parsed.nextPage)
        assertEquals("NEXT_CONT_TOKEN_123", parsed.nextPage?.id)
    }
}
