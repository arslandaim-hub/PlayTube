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

    @Test
    fun `parseDirectAudioStreams extracts audio adaptive formats and ignores video formats`() {
        val payload = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": { "lengthSeconds": "214" },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "itag": 137,
                    "url": "https://rr1---sn.googlevideo.com/videoplayback?itag=137&c=ANDROID_VR",
                    "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                    "bitrate": 2400000
                  },
                  {
                    "itag": 140,
                    "url": "https://rr1---sn.googlevideo.com/videoplayback?itag=140&c=ANDROID_VR",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 129800,
                    "contentLength": "3456789"
                  },
                  {
                    "itag": 251,
                    "url": "https://rr1---sn.googlevideo.com/videoplayback?itag=251&c=ANDROID_VR",
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "bitrate": 160000,
                    "contentLength": "4123456"
                  }
                ]
              }
            }
        """.trimIndent()

        val result = client.parseDirectAudioStreams(payload)
        assertNotNull(result)
        assertEquals(214_000L, result?.durationMs)
        assertEquals(2, result?.streams?.size)
        assertEquals(140, result?.streams?.get(0)?.itag)
        assertEquals("M4A", result?.streams?.get(0)?.format)
        assertEquals("mp4a.40.2", result?.streams?.get(0)?.codec)
        assertEquals(251, result?.streams?.get(1)?.itag)
        assertEquals("WEBMA", result?.streams?.get(1)?.format)
        assertEquals("opus", result?.streams?.get(1)?.codec)
    }

    @Test
    fun `parseHomeMoodChips extracts live FEmusic_home mood chips and ignores non-home chips`() {
        val payload = """
            {
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "header": {
                            "chipCloudRenderer": {
                              "chips": [
                                {
                                  "chipCloudChipRenderer": {
                                    "text": { "runs": [{ "text": "Workout" }] },
                                    "navigationEndpoint": {
                                      "browseEndpoint": { "browseId": "FEmusic_home", "params": "liveWorkoutParam123" }
                                    }
                                  }
                                },
                                {
                                  "chipCloudChipRenderer": {
                                    "text": { "runs": [{ "text": "Focus" }] },
                                    "navigationEndpoint": {
                                      "browseEndpoint": { "browseId": "FEmusic_home", "params": "liveFocusParam456" }
                                    }
                                  }
                                },
                                {
                                  "chipCloudChipRenderer": {
                                    "text": { "runs": [{ "text": "Explore Other" }] },
                                    "navigationEndpoint": {
                                      "browseEndpoint": { "browseId": "FEmusic_explore", "params": "ignoredParam" }
                                    }
                                  }
                                }
                              ]
                            }
                          }
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val chips = client.parseHomeMoodChips(payload)
        assertEquals(2, chips.size)
        assertEquals("workout", chips[0].id)
        assertEquals("Workout", chips[0].label)
        assertEquals("liveWorkoutParam123", chips[0].params)
        assertEquals("focus", chips[1].id)
        assertEquals("liveFocusParam456", chips[1].params)
    }

    @Test
    fun `mergeAllAndSongsSearchResults combines full song list with ALL top result and collections`() {
        val topTrack = com.arslandaim.playtube.domain.model.music.MusicTrack(
            videoId = "top1",
            title = "Blinding Lights",
            artist = "The Weeknd",
            thumbnailUrl = "https://img/top1.jpg"
        )
        val song1 = com.arslandaim.playtube.domain.model.music.MusicTrack(
            videoId = "s1",
            title = "Starboy",
            artist = "The Weeknd",
            thumbnailUrl = "https://img/s1.jpg"
        )
        val song2 = com.arslandaim.playtube.domain.model.music.MusicTrack(
            videoId = "s2",
            title = "Save Your Tears",
            artist = "The Weeknd",
            thumbnailUrl = "https://img/s2.jpg"
        )
        val allOnlyTrack = com.arslandaim.playtube.domain.model.music.MusicTrack(
            videoId = "v3",
            title = "Live Performance",
            artist = "The Weeknd",
            thumbnailUrl = "https://img/v3.jpg"
        )
        val album = com.arslandaim.playtube.domain.model.music.MusicCollectionItem(
            id = "MPREb_after_hours",
            title = "After Hours",
            subtitle = "Album • The Weeknd",
            thumbnailUrl = "https://img/ah.jpg",
            type = com.arslandaim.playtube.domain.model.music.MusicCollectionType.ALBUM
        )

        val merged = com.arslandaim.playtube.data.repository.MusicRepositoryImpl.mergeAllAndSongsSearchResults(
            allResult = com.arslandaim.playtube.domain.model.music.MusicSearchResult(
                topResultTrack = topTrack,
                tracks = listOf(song1, allOnlyTrack),
                collections = listOf(album)
            ),
            songsResult = com.arslandaim.playtube.domain.model.music.MusicSearchResult(
                tracks = listOf(song1, song2)
            )
        )

        assertEquals(topTrack, merged.topResultTrack)
        assertEquals(listOf("s1", "s2", "v3"), merged.tracks.map { it.videoId })
        assertEquals(listOf("MPREb_after_hours"), merged.collections.map { it.id })
    }

    @Test
    fun `mergeAllAndSongsSearchResults preserves top artist collection from ALL search`() {
        val artistTop = com.arslandaim.playtube.domain.model.music.MusicCollectionItem(
            id = "UC_artist",
            title = "Daft Punk",
            subtitle = "Artist",
            thumbnailUrl = "https://img/dp.jpg",
            type = com.arslandaim.playtube.domain.model.music.MusicCollectionType.ARTIST
        )
        val song = com.arslandaim.playtube.domain.model.music.MusicTrack(
            videoId = "dp1",
            title = "Get Lucky",
            artist = "Daft Punk",
            thumbnailUrl = "https://img/dp1.jpg"
        )

        val merged = com.arslandaim.playtube.data.repository.MusicRepositoryImpl.mergeAllAndSongsSearchResults(
            allResult = com.arslandaim.playtube.domain.model.music.MusicSearchResult(
                topResultCollection = artistTop,
                collections = listOf(artistTop)
            ),
            songsResult = com.arslandaim.playtube.domain.model.music.MusicSearchResult(
                topResultTrack = song,
                tracks = listOf(song)
            )
        )

        assertEquals(null, merged.topResultTrack)
        assertEquals(artistTop, merged.topResultCollection)
        assertEquals(listOf("dp1"), merged.tracks.map { it.videoId })
    }

    @Test
    fun `parseDirectAudioStreams filters yt_otf and classifies ORIGINAL vs DUBBED tracks`() {
        val payload = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": { "lengthSeconds": "210" },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "itag": 251,
                    "url": "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=251&source=yt_otf",
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "averageBitrate": 160000
                  },
                  {
                    "itag": 140,
                    "url": "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=140",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "averageBitrate": 129000,
                    "approxDurationMs": "210450",
                    "audioTrack": {
                      "id": "es.3",
                      "displayName": "Spanish dubbed",
                      "audioIsDefault": false
                    }
                  },
                  {
                    "itag": 251,
                    "url": "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=251",
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "averageBitrate": 158000,
                    "contentLength": "4150200",
                    "approxDurationMs": "210450",
                    "audioTrack": {
                      "id": "en.4",
                      "displayName": "English original",
                      "audioIsDefault": true
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val result = client.parseDirectAudioStreams(payload)
        assertNotNull(result)
        assertEquals(210_450L, result!!.durationMs)
        assertEquals(2, result.streams.size)

        val dubbed = result.streams.first { it.itag == 140 }
        assertEquals("DUBBED", dubbed.trackType)
        assertEquals("es", dubbed.languageTag)

        val original = result.streams.first { it.itag == 251 }
        assertEquals("ORIGINAL", original.trackType)
        assertEquals("WEBMA", original.format)
        assertEquals("audio/webm", original.mimeType)
        assertEquals("opus", original.codec)
        assertEquals(4_150_200L, original.size)
    }

    @Test
    fun `orderedDirectAudioProfiles moves gated profile behind healthy backup`() {
        io.mockk.mockkObject(com.arslandaim.playtube.utils.PTLog)
        try {
            io.mockk.every { com.arslandaim.playtube.utils.PTLog.w(any(), any()) } returns Unit
            val gateTracker = com.arslandaim.playtube.data.network.ClientGateTracker()
            val trackedClient = YouTubeMusicClient(OkHttpClient(), gateTracker)

            assertEquals(
                YouTubeMusicClient.DirectAudioProfile.ANDROID_VR,
                trackedClient.orderedDirectAudioProfiles().first()
            )

            // Trip ANDROID_VR circuit breaker (3 consecutive 403 failures)
            repeat(3) {
                gateTracker.recordFailure(YouTubeMusicClient.DirectAudioProfile.ANDROID_VR.gateKey, 403)
            }

            assertEquals(
                listOf(
                    YouTubeMusicClient.DirectAudioProfile.IOS_PRODUCER,
                    YouTubeMusicClient.DirectAudioProfile.ANDROID_VR
                ),
                trackedClient.orderedDirectAudioProfiles()
            )
        } finally {
            io.mockk.unmockkObject(com.arslandaim.playtube.utils.PTLog)
        }
    }
}

