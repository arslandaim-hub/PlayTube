/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.VideoUtils
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton
import javax.xml.parsers.SAXParserFactory

@Singleton
class ChannelRssParser @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    suspend fun fetchChannelFeed(channelId: String): List<VideoItem> {
        val cid = if (channelId.startsWith("UC") && !channelId.contains("/")) {
            channelId
        } else {
            VideoUtils.extractChannelId(channelId) ?: channelId
        }
        val url = "https://www.youtube.com/feeds/videos.xml?channel_id=$cid"

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Constants.DEFAULT_USER_AGENT)
            .build()

        return try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val xmlString = response.body.string()
                parseFeedXml(xmlString, cid)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parseFeedXml(xml: String, channelId: String): List<VideoItem> {
        if (xml.isBlank()) return emptyList()
        val videos = mutableListOf<VideoItem>()

        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }

        val handler = object : DefaultHandler() {
            private var inEntry = false
            private var currentTag = ""
            private val textBuffer = StringBuilder()

            private var videoId = ""
            private var title = ""
            private var description = ""
            private var authorName = ""
            private var publishedIso = ""
            private var thumbnailUrl = ""
            private var viewCount = 0L
            private var isShort = false

            private fun resolveTagName(localName: String?, qName: String?): String {
                return qName?.takeIf { it.isNotBlank() }
                    ?: localName?.takeIf { it.isNotBlank() }
                    ?: ""
            }

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes
            ) {
                val tagName = resolveTagName(localName, qName)
                currentTag = tagName
                textBuffer.setLength(0)

                if (tagName == "entry" || localName == "entry") {
                    inEntry = true
                    videoId = ""
                    title = ""
                    description = ""
                    authorName = ""
                    publishedIso = ""
                    thumbnailUrl = ""
                    viewCount = 0L
                    isShort = false
                    return
                }

                if (!inEntry) return

                when {
                    tagName == "link" || localName == "link" -> {
                        val rel = attributes.getValue("rel")
                        val href = attributes.getValue("href")
                        if ((rel == null || rel.equals("alternate", ignoreCase = true)) &&
                            href?.contains("/shorts/", ignoreCase = true) == true
                        ) {
                            isShort = true
                        }
                    }
                    tagName == "media:thumbnail" || localName == "thumbnail" -> {
                        val url = attributes.getValue("url")
                        val thumbWidth = attributes.getValue("width")?.toIntOrNull()
                        val thumbHeight = attributes.getValue("height")?.toIntOrNull()
                        if (thumbWidth != null && thumbHeight != null && thumbWidth > 0 && thumbHeight > thumbWidth) {
                            isShort = true
                        }
                        if (VideoUtils.isVerticalShortsThumbnailUrl(url)) {
                            isShort = true
                        }
                        if (!url.isNullOrBlank() && thumbnailUrl.isEmpty()) {
                            thumbnailUrl = url
                        }
                    }
                    tagName == "media:statistics" || localName == "statistics" -> {
                        val views = attributes.getValue("views")
                        viewCount = views?.toLongOrNull() ?: 0L
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inEntry && currentTag.isNotEmpty()) {
                    textBuffer.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                if (!inEntry) return
                val tagName = resolveTagName(localName, qName)
                val value = textBuffer.toString().trim()

                when {
                    tagName == "yt:videoId" || localName == "videoId" -> {
                        if (value.isNotEmpty()) videoId = value
                    }
                    tagName == "title" || localName == "title" -> {
                        if (title.isEmpty() && value.isNotEmpty()) title = value
                    }
                    tagName == "media:description" || localName == "description" -> {
                        if (description.isEmpty() && value.isNotEmpty()) description = value
                    }
                    tagName == "name" || localName == "name" -> {
                        if (authorName.isEmpty() && value.isNotEmpty()) authorName = value
                    }
                    tagName == "published" || localName == "published" -> {
                        if (publishedIso.isEmpty() && value.isNotEmpty()) publishedIso = value
                    }
                    tagName == "entry" || localName == "entry" -> {
                        if (videoId.isNotBlank() && title.isNotBlank()) {
                            val rawDate = try {
                                OffsetDateTime.parse(publishedIso).toInstant().toEpochMilli()
                            } catch (_: Exception) {
                                System.currentTimeMillis()
                            }
                            val formattedDate = VideoUtils.formatRelativeTime(publishedIso)
                            val finalThumb = if (thumbnailUrl.isNotBlank()) {
                                thumbnailUrl
                            } else {
                                VideoUtils.getThumbnailForList(videoId)
                            }
                            val detectedShort = isShort ||
                                VideoUtils.hasShortsHashtag(title) ||
                                VideoUtils.hasShortsHashtag(description)

                            videos.add(
                                VideoItem(
                                    id = videoId,
                                    title = title,
                                    thumbnailUrl = finalThumb,
                                    uploaderName = authorName.ifBlank { "Channel" },
                                    uploaderUrl = Constants.YouTube.CHANNEL_URL_PREFIX + channelId,
                                    viewCount = viewCount,
                                    uploadDate = formattedDate,
                                    rawUploadDate = rawDate,
                                    duration = 0L,
                                    isShort = detectedShort
                                )
                            )
                        }
                        inEntry = false
                    }
                }
                currentTag = ""
                textBuffer.setLength(0)
            }
        }

        factory.newSAXParser().parse(InputSource(StringReader(xml)), handler)
        return videos
    }
}
