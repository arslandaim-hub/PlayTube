/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.domain.model.ChannelPostAttachment
import com.arslandaim.playtube.utils.PTLog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class YouTubeChannelPostsHelperTest {

    private lateinit var helper: YouTubeChannelPostsHelper

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        helper = YouTubeChannelPostsHelper(mockk(relaxed = true))
    }

    @After
    fun tearDown() {
        unmockkObject(PTLog)
    }

    @Test
    fun `parses text, multi-image, poll, quiz, embedded video, shared repost, and continuation token`() {
        val rawJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "title": "Posts",
                        "selected": true,
                        "endpoint": {
                          "commandMetadata": { "webCommandMetadata": { "url": "/@creator/posts" } },
                          "browseEndpoint": { "browseId": "UC_TEST_123", "params": "EgVwb3N0cw==" }
                        },
                        "content": {
                          "sectionListRenderer": {
                            "contents": [
                              {
                                "itemSectionRenderer": {
                                  "contents": [
                                    {
                                      "backstagePostThreadRenderer": {
                                        "post": {
                                          "backstagePostRenderer": {
                                            "postId": "Ugkx_multi_img_1",
                                            "authorText": { "runs": [ { "text": "Tech Creator" } ] },
                                            "authorThumbnail": { "thumbnails": [ { "url": "//yt3.ggpht.com/avatar.jpg", "width": 88, "height": 88 } ] },
                                            "publishedTimeText": { "runs": [ { "text": "2 days ago" } ] },
                                            "contentText": {
                                              "runs": [
                                                { "text": "Check out our new studio! " },
                                                {
                                                  "text": "https://example.com/long-article...",
                                                  "navigationEndpoint": {
                                                    "urlEndpoint": {
                                                      "url": "https://www.youtube.com/redirect?q=https%3A%2F%2Fexample.com%2Flong-article-full&event=backstage"
                                                    }
                                                  }
                                                }
                                              ]
                                            },
                                            "voteCount": { "simpleText": "14K" },
                                            "actionButtons": {
                                              "commentActionButtonsRenderer": {
                                                "replyButton": { "buttonRenderer": { "text": { "simpleText": "320" } } }
                                              }
                                            },
                                            "backstageAttachment": {
                                              "postMultiImageRenderer": {
                                                "images": [
                                                  { "backstageImageRenderer": { "image": { "thumbnails": [ { "url": "https://img/1.jpg", "width": 1200, "height": 800 } ] } } },
                                                  { "backstageImageRenderer": { "image": { "thumbnails": [ { "url": "https://img/2.jpg", "width": 1200, "height": 800 } ] } } }
                                                ]
                                              }
                                            }
                                          }
                                        }
                                      }
                                    },
                                    {
                                      "backstagePostThreadRenderer": {
                                        "post": {
                                          "backstagePostRenderer": {
                                            "postId": "Ugkx_poll_2",
                                            "authorText": { "runs": [ { "text": "Tech Creator" } ] },
                                            "publishedTimeText": { "runs": [ { "text": "5 days ago" } ] },
                                            "contentText": { "runs": [ { "text": "Next review?" } ] },
                                            "backstageAttachment": {
                                              "pollRenderer": {
                                                "totalVotes": { "simpleText": "42K votes" },
                                                "choices": [
                                                  { "text": { "runs": [ { "text": "Pixel 10" } ] }, "votePercentageIfNotSelected": { "simpleText": "65%" }, "voteRatioIfNotSelected": 0.65 },
                                                  { "text": { "runs": [ { "text": "Galaxy S26" } ] }, "votePercentageIfNotSelected": { "simpleText": "35%" }, "voteRatioIfNotSelected": 0.35 }
                                                ]
                                              }
                                            }
                                          }
                                        }
                                      }
                                    },
                                    {
                                      "backstagePostThreadRenderer": {
                                        "post": {
                                          "backstagePostRenderer": {
                                            "postId": "Ugkx_quiz_3",
                                            "authorText": { "runs": [ { "text": "Tech Creator" } ] },
                                            "contentText": { "runs": [ { "text": "Android 1st version year?" } ] },
                                            "backstageAttachment": {
                                              "quizRenderer": {
                                                "totalVotes": { "simpleText": "10K votes" },
                                                "choices": [
                                                  { "text": { "runs": [ { "text": "2008" } ] }, "isCorrect": true, "explanation": { "simpleText": "HTC Dream launched in 2008." } },
                                                  { "text": { "runs": [ { "text": "2010" } ] }, "isCorrect": false }
                                                ]
                                              }
                                            }
                                          }
                                        }
                                      }
                                    },
                                    {
                                      "backstagePostThreadRenderer": {
                                        "post": {
                                          "backstagePostRenderer": {
                                            "postId": "Ugkx_video_4",
                                            "authorText": { "runs": [ { "text": "Tech Creator" } ] },
                                            "contentText": { "runs": [ { "text": "New video is live!" } ] },
                                            "backstageAttachment": {
                                              "videoRenderer": {
                                                "videoId": "dQw4w9WgXcQ",
                                                "title": { "runs": [ { "text": "Full Camera Deep Dive" } ] },
                                                "lengthText": { "simpleText": "12:34" },
                                                "viewCountText": { "simpleText": "1.2M views" },
                                                "publishedTimeText": { "simpleText": "1 day ago" },
                                                "thumbnail": { "thumbnails": [ { "url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", "width": 480, "height": 360 } ] }
                                              }
                                            }
                                          }
                                        }
                                      }
                                    },
                                    {
                                      "backstagePostThreadRenderer": {
                                        "post": {
                                          "sharedPostRenderer": {
                                            "postId": "Ugkx_shared_5",
                                            "authorText": { "runs": [ { "text": "Tech Creator" } ] },
                                            "publishedTimeText": { "runs": [ { "text": "1 week ago" } ] },
                                            "content": { "runs": [ { "text": "Awesome breakdown!" } ] },
                                            "originalPost": {
                                              "backstagePostRenderer": {
                                                "postId": "Ugkx_orig_99",
                                                "authorText": { "runs": [ { "text": "Partner Channel" } ] },
                                                "contentText": { "runs": [ { "text": "Original community post text" } ] }
                                              }
                                            }
                                          }
                                        }
                                      }
                                    },
                                    {
                                      "continuationItemRenderer": {
                                        "continuationEndpoint": {
                                          "continuationCommand": { "token": "NEXT_POSTS_TOKEN_ABC" }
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
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = helper.parsePostsResponse(rawJson, fallbackChannelId = "UC_TEST_123")
        assertTrue(parsed.selectedTabWasPosts)
        assertEquals(5, parsed.result.items.size)
        assertEquals("NEXT_POSTS_TOKEN_ABC", parsed.result.nextPage?.id)

        // 1. Multi-image post with expanded redirect URL & normalized protocol-relative avatar
        val imgPost = parsed.result.items[0]
        assertEquals("Ugkx_multi_img_1", imgPost.id)
        assertEquals("https://yt3.ggpht.com/avatar.jpg", imgPost.authorAvatarUrl)
        assertEquals("Check out our new studio! https://example.com/long-article-full", imgPost.contentText)
        assertEquals("14K", imgPost.likeCountText)
        assertEquals("320", imgPost.replyCountText)
        val imgs = imgPost.attachment as ChannelPostAttachment.Images
        assertEquals(listOf("https://img/1.jpg", "https://img/2.jpg"), imgs.urls)
        assertEquals(1.5f, imgs.aspectRatio, 0.01f)

        // 2. Poll post
        val poll = parsed.result.items[1].attachment as ChannelPostAttachment.Poll
        assertFalse(poll.isQuiz)
        assertEquals("42K votes", poll.totalVotesText)
        assertEquals(2, poll.choices.size)
        assertEquals("Pixel 10", poll.choices[0].text)
        assertEquals("65%", poll.choices[0].votePercentageText)

        // 3. Quiz post
        val quiz = parsed.result.items[2].attachment as ChannelPostAttachment.Poll
        assertTrue(quiz.isQuiz)
        assertEquals(true, quiz.choices[0].isCorrect)
        assertEquals("HTC Dream launched in 2008.", quiz.choices[0].explanation)

        // 4. Embedded video post
        val vidAtt = parsed.result.items[3].attachment as ChannelPostAttachment.Video
        assertEquals("dQw4w9WgXcQ", vidAtt.video.id)
        assertEquals(754L, vidAtt.video.duration)
        assertEquals(1_200_000L, vidAtt.video.viewCount)
        assertFalse(vidAtt.video.isShort)

        // 5. Shared repost
        val sharedPost = parsed.result.items[4]
        assertEquals("Awesome breakdown!", sharedPost.contentText)
        assertNotNull(sharedPost.sharedPost)
        assertEquals("Partner Channel", sharedPost.sharedPost?.authorName)
        assertEquals("Original community post text", sharedPost.sharedPost?.contentText)
    }

    @Test
    fun `discovers custom community tab params when default params land on another tab`() {
        val rawJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "title": "Home",
                        "selected": true,
                        "endpoint": { "commandMetadata": { "webCommandMetadata": { "url": "/@creator/featured" } } }
                      }
                    },
                    {
                      "tabRenderer": {
                        "title": "Community",
                        "selected": false,
                        "endpoint": {
                          "commandMetadata": { "webCommandMetadata": { "url": "/@creator/community" } },
                          "browseEndpoint": { "browseId": "UC_ALT_999", "params": "Egljb21tdW5pdHnyBgQKAkoA" }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = helper.parsePostsResponse(rawJson, fallbackChannelId = "UC_ALT_999")
        assertFalse(parsed.selectedTabWasPosts)
        assertTrue(parsed.result.items.isEmpty())
        assertEquals("Egljb21tdW5pdHnyBgQKAkoA", parsed.discoveredPostsTabParams)
        assertEquals("UC_ALT_999", parsed.discoveredPostsBrowseId)
    }

    @Test
    fun `parses continuation page response via onResponseReceivedEndpoints`() {
        val rawJson = """
            {
              "onResponseReceivedEndpoints": [
                {
                  "appendContinuationItemsAction": {
                    "continuationItems": [
                      {
                        "backstagePostThreadRenderer": {
                          "post": {
                            "backstagePostRenderer": {
                              "postId": "Ugkx_page2_post",
                              "authorText": { "runs": [ { "text": "Creator" } ] },
                              "contentText": { "runs": [ { "text": "Older post from page 2" } ] }
                            }
                          }
                        }
                      },
                      {
                        "continuationItemRenderer": {
                          "continuationEndpoint": {
                            "continuationCommand": { "token": "TOKEN_PAGE_3" }
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = helper.parsePostsResponse(rawJson, isContinuation = true)
        assertEquals(listOf("Ugkx_page2_post"), parsed.result.items.map { it.id })
        assertEquals("TOKEN_PAGE_3", parsed.result.nextPage?.id)
    }
}
