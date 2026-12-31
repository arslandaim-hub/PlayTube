/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network.music

import com.arslandaim.playtube.domain.model.music.MusicCollectionType
import com.arslandaim.playtube.domain.model.music.MusicShelfLayout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeMusicClientTest {

    private val client = YouTubeMusicClient(OkHttpClient())

    @Test
    fun `parseBrowseShelves extracts quick picks tracks and album carousels`() {
        val payload = """
            {
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [
                            {
                              "musicCarouselShelfRenderer": {
                                "header": {
                                  "musicCarouselShelfBasicHeaderRenderer": {
                                    "title": { "runs": [{ "text": "Quick picks" }] },
                                    "strapline": { "runs": [{ "text": "START RADIO FROM A SONG" }] }
                                  }
                                },
                                "contents": [
                                  {
                                    "musicResponsiveListItemRenderer": {
                                      "thumbnail": {
                                        "musicThumbnailRenderer": {
                                          "thumbnail": {
                                            "thumbnails": [{ "url": "https://lh3.googleusercontent.com/t1", "width": 120 }]
                                          }
                                        }
                                      },
                                      "flexColumns": [
                                        {
                                          "musicResponsiveListItemFlexColumnRenderer": {
                                            "text": {
                                              "runs": [{
                                                "text": "Blinding Lights",
                                                "navigationEndpoint": { "watchEndpoint": { "videoId": "fHI8X4OXluQ" } }
                                              }]
                                            }
                                          }
                                        },
                                        {
                                          "musicResponsiveListItemFlexColumnRenderer": {
                                            "text": {
                                              "runs": [
                                                { "text": "The Weeknd", "navigationEndpoint": { "browseEndpoint": { "browseId": "UC0WP5P-ufpRfjbNrmOWwLBQ" } } },
                                                { "text": " • " },
                                                { "text": "After Hours", "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_album1" } } },
                                                { "text": " • " },
                                                { "text": "3:20" }
                                              ]
                                            }
                                          }
                                        }
                                      ]
                                    }
                                  }
                                ]
                              }
                            },
                            {
                              "musicCarouselShelfRenderer": {
                                "header": {
                                  "musicCarouselShelfBasicHeaderRenderer": {
                                    "title": { "runs": [{ "text": "Recommended albums" }] }
                                  }
                                },
                                "contents": [
                                  {
                                    "musicTwoRowItemRenderer": {
                                      "title": { "runs": [{ "text": "Dawn FM" }] },
                                      "subtitle": { "runs": [{ "text": "Album" }, { "text": " • " }, { "text": "The Weeknd" }] },
                                      "navigationEndpoint": {
                                        "browseEndpoint": { "browseId": "MPREb_dawnfm" }
                                      },
                                      "thumbnailRenderer": {
                                        "musicThumbnailRenderer": {
                                          "thumbnail": {
                                            "thumbnails": [{ "url": "https://lh3.googleusercontent.com/dawn", "width": 544 }]
                                          }
                                        }
                                      }
                                    }
                                  }
                                ]
                              }
                            }
                          ]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val shelves = client.parseBrowseShelves(payload)
        assertEquals(2, shelves.size)

        val quickPicks = shelves[0]
        assertEquals("Quick picks", quickPicks.title)
        assertEquals(MusicShelfLayout.QUICK_PICKS_GRID, quickPicks.layout)
        assertEquals(1, quickPicks.tracks.size)
        val track = quickPicks.tracks.first()
        assertEquals("fHI8X4OXluQ", track.videoId)
        assertEquals("Blinding Lights", track.title)
        assertEquals("The Weeknd", track.artist)
        assertEquals("UC0WP5P-ufpRfjbNrmOWwLBQ", track.artistId)
        assertEquals("After Hours", track.album)
        assertEquals(200_000L, track.durationMs)

        val albums = shelves[1]
        assertEquals(MusicShelfLayout.COLLECTION_CAROUSEL, albums.layout)
        assertEquals(1, albums.collections.size)
        assertEquals("MPREb_dawnfm", albums.collections.first().id)
        assertEquals(MusicCollectionType.ALBUM, albums.collections.first().type)
    }

    @Test
    fun `parseNextResult extracts RDAMVM radio queue and lyrics plus related browseIds`() {
        val payload = """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "tabbedRenderer": {
                    "watchNextTabbedResultsRenderer": {
                      "tabs": [
                        {
                          "tabRenderer": {
                            "title": "Up next",
                            "content": {
                              "musicQueueRenderer": {
                                "content": {
                                  "playlistPanelRenderer": {
                                    "contents": [
                                      {
                                        "playlistPanelVideoRenderer": {
                                          "videoId": "seedTrack01",
                                          "title": { "runs": [{ "text": "Starboy" }] },
                                          "longBylineText": { "runs": [{ "text": "The Weeknd" }] },
                                          "lengthText": { "runs": [{ "text": "3:50" }] },
                                          "thumbnail": { "thumbnails": [{ "url": "https://img/1.jpg", "width": 200 }] }
                                        }
                                      },
                                      {
                                        "playlistPanelVideoRenderer": {
                                          "videoId": "radioNext02",
                                          "title": { "runs": [{ "text": "Save Your Tears" }] },
                                          "longBylineText": { "runs": [{ "text": "The Weeknd" }] },
                                          "lengthText": { "runs": [{ "text": "3:35" }] },
                                          "thumbnail": { "thumbnails": [{ "url": "https://img/2.jpg", "width": 200 }] }
                                        }
                                      }
                                    ]
                                  }
                                }
                              }
                            }
                          }
                        },
                        {
                          "tabRenderer": {
                            "title": "Lyrics",
                            "endpoint": { "browseEndpoint": { "browseId": "MPLYt_12345" } }
                          }
                        },
                        {
                          "tabRenderer": {
                            "title": "Related",
                            "endpoint": { "browseEndpoint": { "browseId": "MPTRt_67890" } }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val next = client.parseNextResult(payload)
        assertEquals(2, next.radioTracks.size)
        assertEquals("radioNext02", next.radioTracks[1].videoId)
        assertEquals("Save Your Tears", next.radioTracks[1].title)
        assertEquals(215_000L, next.radioTracks[1].durationMs)
        assertEquals("MPLYt_12345", next.lyricsBrowseId)
        assertEquals("MPTRt_67890", next.relatedBrowseId)
    }

    @Test
    fun `parseLyrics and parseSearchSuggestions handle valid YTMusic responses`() {
        val lyricsPayload = """
            {
              "contents": {
                "sectionListRenderer": {
                  "contents": [{
                    "musicDescriptionShelfRenderer": {
                      "description": { "runs": [{ "text": "Line 1\nLine 2" }] },
                      "footer": { "runs": [{ "text": "Source: LyricFind" }] }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val lyrics = client.parseLyrics(lyricsPayload)
        assertNotNull(lyrics)
        assertEquals("Line 1\nLine 2", lyrics?.text)
        assertEquals("Source: LyricFind", lyrics?.source)

        val suggestionPayload = """
            {
              "contents": [{
                "searchSuggestionsSectionRenderer": {
                  "contents": [
                    { "searchSuggestionRenderer": { "navigationEndpoint": { "searchEndpoint": { "query": "daft punk" } } } },
                    { "searchSuggestionRenderer": { "navigationEndpoint": { "searchEndpoint": { "query": "daft punk instant crush" } } } }
                  ]
                }
              }]
            }
        """.trimIndent()

        val suggestions = client.parseSearchSuggestions(suggestionPayload)
        assertEquals(listOf("daft punk", "daft punk instant crush"), suggestions)
        assertTrue(suggestions.size == 2)
    }
}
