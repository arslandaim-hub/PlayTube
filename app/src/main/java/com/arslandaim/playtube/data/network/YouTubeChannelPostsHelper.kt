/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.domain.model.ChannelPostAttachment
import com.arslandaim.playtube.domain.model.ChannelPostItem
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.PlaylistItem
import com.arslandaim.playtube.domain.model.PostPollChoice
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.net.URLDecoder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches and parses YouTube Channel Posts (Community tab) via InnerTube `/youtubei/v1/browse`.
 *
 * Upstream NewPipeExtractor v0.27.2 does not extract YouTube's Posts/Community tab
 * (`backstagePostThreadRenderer`, `backstagePostRenderer`, `sharedPostRenderer`).
 * Uses `NewPipe.getDownloader()` so requests share PlayTube's OkHttp pool, consent cookies,
 * proxy settings, and localization.
 */
@Singleton
open class YouTubeChannelPostsHelper @Inject constructor(
    private val initializer: NewPipeInitializer
) {
    companion object {
        private const val TAG = "YouTubeChannelPosts"
        internal const val BROWSE_ENDPOINT_URL = "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false"
        private const val FALLBACK_WEB_CLIENT_VERSION = "2.20260214.01.00"

        // Protobuf field 2 = "posts" (\x12\x05posts)
        internal const val DEFAULT_POSTS_TAB_PARAMS = "EgVwb3N0cw=="

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }

    open suspend fun fetchChannelPosts(
        channelId: String,
        fallbackChannelName: String? = null,
        fallbackAvatarUrl: String? = null,
        page: Page? = null
    ): PaginatedList<ChannelPostItem> {
        val cleanChannelId = normalizeChannelId(channelId)
        if (page == null && cleanChannelId == null) {
            return PaginatedList(emptyList(), null)
        }

        initializer.ensureInitialized()
        return withContext(Dispatchers.IO) {
            try {
                if (page != null) {
                    val continuationToken = page.id?.trim().orEmpty()
                    if (continuationToken.isBlank()) {
                        return@withContext PaginatedList(emptyList(), null)
                    }
                    val rawBody = executeBrowseRequest(
                        browseId = null,
                        params = null,
                        continuationToken = continuationToken
                    ) ?: return@withContext PaginatedList(emptyList(), null)

                    return@withContext parsePostsResponse(
                        rawJson = rawBody,
                        fallbackChannelId = cleanChannelId,
                        fallbackChannelName = fallbackChannelName,
                        fallbackAvatarUrl = fallbackAvatarUrl,
                        isContinuation = true
                    ).result
                }

                val initialBody = executeBrowseRequest(
                    browseId = cleanChannelId,
                    params = DEFAULT_POSTS_TAB_PARAMS,
                    continuationToken = null
                ) ?: return@withContext PaginatedList(emptyList(), null)

                val firstAttempt = parsePostsResponse(
                    rawJson = initialBody,
                    fallbackChannelId = cleanChannelId,
                    fallbackChannelName = fallbackChannelName,
                    fallbackAvatarUrl = fallbackAvatarUrl,
                    isContinuation = false
                )

                if (firstAttempt.result.items.isNotEmpty() || firstAttempt.selectedTabWasPosts) {
                    return@withContext firstAttempt.result
                }

                // If YouTube returned a different params token for this channel's Posts/Community tab,
                // follow that exact tab endpoint once.
                val discoveredParams = firstAttempt.discoveredPostsTabParams
                if (!discoveredParams.isNullOrBlank() && discoveredParams != DEFAULT_POSTS_TAB_PARAMS) {
                    val retryBody = executeBrowseRequest(
                        browseId = firstAttempt.discoveredPostsBrowseId ?: cleanChannelId,
                        params = discoveredParams,
                        continuationToken = null
                    ) ?: return@withContext PaginatedList(emptyList(), null)

                    return@withContext parsePostsResponse(
                        rawJson = retryBody,
                        fallbackChannelId = cleanChannelId,
                        fallbackChannelName = fallbackChannelName,
                        fallbackAvatarUrl = fallbackAvatarUrl,
                        isContinuation = false
                    ).result
                }

                firstAttempt.result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to fetch channel posts for $channelId: ${e.message}")
                PaginatedList(emptyList(), null)
            }
        }
    }

    private fun normalizeChannelId(channelIdOrUrl: String): String? {
        val trimmed = channelIdOrUrl.trim()
        if (trimmed.startsWith("UC") && !trimmed.contains("/")) {
            return trimmed
        }
        return VideoUtils.extractChannelId(trimmed)?.takeIf { it.startsWith("UC") }
    }

    private fun executeBrowseRequest(
        browseId: String?,
        params: String?,
        continuationToken: String?
    ): String? {
        val localization = runCatching { NewPipe.getPreferredLocalization() }.getOrNull() ?: Localization.DEFAULT
        val contentCountry = runCatching { NewPipe.getPreferredContentCountry() }.getOrNull() ?: ContentCountry.DEFAULT
        val clientVersion = runCatching { YoutubeParsingHelper.getClientVersion() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: FALLBACK_WEB_CLIENT_VERSION

        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB")
                    put("clientVersion", clientVersion)
                    put("hl", localization.localizationCode)
                    put("gl", contentCountry.countryCode)
                    put("platform", "DESKTOP")
                    put("utcOffsetMinutes", 0)
                }
                putJsonObject("request") {
                    putJsonArray("internalExperimentFlags") {}
                    put("useSsl", true)
                }
                putJsonObject("user") {
                    put("lockedSafetyMode", false)
                }
            }
            if (!continuationToken.isNullOrBlank()) {
                put("continuation", continuationToken)
            } else if (!browseId.isNullOrBlank()) {
                put("browseId", browseId)
                if (!params.isNullOrBlank()) {
                    put("params", params)
                }
            }
        }

        val headers = mapOf(
            "X-YouTube-Client-Name" to listOf("1"),
            "X-YouTube-Client-Version" to listOf(clientVersion),
            "User-Agent" to listOf(Constants.DESKTOP_USER_AGENT),
            "Cookie" to listOf(Constants.YouTube.CONSENT_COOKIE),
            "Origin" to listOf(Constants.YouTube.BASE_URL),
            "Referer" to listOf("${Constants.YouTube.BASE_URL}/")
        )

        val response = NewPipe.getDownloader().postWithContentTypeJson(
            BROWSE_ENDPOINT_URL,
            headers,
            payload.toString().toByteArray(Charsets.UTF_8),
            localization
        )
        val body = response.responseBody()
        return if (response.responseCode() in 200..299 && body.isNotBlank()) body else null
    }

    internal data class ParsedPostsPayload(
        val result: PaginatedList<ChannelPostItem>,
        val selectedTabWasPosts: Boolean = false,
        val discoveredPostsTabParams: String? = null,
        val discoveredPostsBrowseId: String? = null
    )

    internal fun parsePostsResponse(
        rawJson: String,
        fallbackChannelId: String? = null,
        fallbackChannelName: String? = null,
        fallbackAvatarUrl: String? = null,
        isContinuation: Boolean = false
    ): ParsedPostsPayload {
        if (rawJson.isBlank()) {
            return ParsedPostsPayload(PaginatedList(emptyList(), null))
        }
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return ParsedPostsPayload(PaginatedList(emptyList(), null))

        val items = ArrayList<ChannelPostItem>()
        val seenIds = HashSet<String>()
        var nextContinuationToken: String? = null
        var selectedTabWasPosts = false
        var discoveredPostsTabParams: String? = null
        var discoveredPostsBrowseId: String? = null

        fun addPostIfUnique(post: ChannelPostItem?) {
            if (post == null || post.id.isBlank()) return
            if (seenIds.add(post.id)) {
                items.add(post)
            }
        }

        fun inspectNode(node: JsonObject) {
            node["continuationItemRenderer"]?.objOrNull()?.let { cont ->
                extractContinuationToken(cont)?.let { token ->
                    nextContinuationToken = token
                }
            }

            node["backstagePostThreadRenderer"]?.objOrNull()?.let { thread ->
                val postWrapper = thread["post"]?.objOrNull()
                postWrapper?.get("backstagePostRenderer")?.objOrNull()?.let { postObj ->
                    addPostIfUnique(
                        parseBackstagePostRenderer(
                            postObj = postObj,
                            fallbackChannelId = fallbackChannelId,
                            fallbackChannelName = fallbackChannelName,
                            fallbackAvatarUrl = fallbackAvatarUrl
                        )
                    )
                }
                postWrapper?.get("sharedPostRenderer")?.objOrNull()?.let { sharedObj ->
                    addPostIfUnique(
                        parseSharedPostRenderer(
                            sharedObj = sharedObj,
                            fallbackChannelId = fallbackChannelId,
                            fallbackChannelName = fallbackChannelName,
                            fallbackAvatarUrl = fallbackAvatarUrl
                        )
                    )
                }
            }

            node["backstagePostRenderer"]?.objOrNull()?.let { postObj ->
                addPostIfUnique(
                    parseBackstagePostRenderer(
                        postObj = postObj,
                        fallbackChannelId = fallbackChannelId,
                        fallbackChannelName = fallbackChannelName,
                        fallbackAvatarUrl = fallbackAvatarUrl
                    )
                )
            }

            node["sharedPostRenderer"]?.objOrNull()?.let { sharedObj ->
                addPostIfUnique(
                    parseSharedPostRenderer(
                        sharedObj = sharedObj,
                        fallbackChannelId = fallbackChannelId,
                        fallbackChannelName = fallbackChannelName,
                        fallbackAvatarUrl = fallbackAvatarUrl
                    )
                )
            }

            node["itemSectionRenderer"]?.objOrNull()?.get("contents")?.arrOrNull()?.forEach { child ->
                child.objOrNull()?.let(::inspectNode)
            }

            node["sectionListRenderer"]?.objOrNull()?.get("contents")?.arrOrNull()?.forEach { child ->
                child.objOrNull()?.let(::inspectNode)
            }

            node["richGridRenderer"]?.objOrNull()?.get("contents")?.arrOrNull()?.forEach { child ->
                child.objOrNull()?.let(::inspectNode)
            }

            node["richItemRenderer"]?.objOrNull()?.get("content")?.objOrNull()?.let(::inspectNode)
        }

        if (!isContinuation) {
            val browseContents = root["contents"]?.objOrNull()
            val tabs = browseContents?.get("twoColumnBrowseResultsRenderer")?.objOrNull()?.get("tabs")?.arrOrNull()
                ?: browseContents?.get("singleColumnBrowseResultsRenderer")?.objOrNull()?.get("tabs")?.arrOrNull()

            if (tabs != null) {
                for (tabElement in tabs) {
                    val tabRenderer = tabElement.objOrNull()?.get("tabRenderer")?.objOrNull() ?: continue
                    val isPosts = isPostsOrCommunityTab(tabRenderer)
                    val isSelected = tabRenderer["selected"]?.boolValueOrNull() == true
                    val browseEndpoint = tabRenderer["endpoint"]?.objOrNull()?.get("browseEndpoint")?.objOrNull()

                    if (isPosts) {
                        discoveredPostsTabParams = browseEndpoint?.get("params")?.strOrNull()
                        discoveredPostsBrowseId = browseEndpoint?.get("browseId")?.strOrNull()
                        if (isSelected || tabRenderer.containsKey("content")) {
                            selectedTabWasPosts = true
                            tabRenderer["content"]?.objOrNull()?.let(::inspectNode)
                        }
                    } else if (isSelected && tabRenderer.containsKey("content") && discoveredPostsTabParams == null) {
                        // In case YouTube localized the tab title without URL suffix, still inspect if it holds backstage posts.
                        val candidateContent = tabRenderer["content"]?.objOrNull()
                        if (candidateContent != null && containsBackstagePosts(candidateContent)) {
                            selectedTabWasPosts = true
                            inspectNode(candidateContent)
                        }
                    }
                }
            } else {
                browseContents?.get("sectionListRenderer")?.objOrNull()?.let(::inspectNode)
            }
        }

        // Parse continuation payloads (used both for page 2+ and reload commands)
        listOf(
            "onResponseReceivedEndpoints",
            "onResponseReceivedActions",
            "onResponseReceivedCommands"
        ).forEach { key ->
            root[key]?.arrOrNull()?.forEach { action ->
                val actionObj = action.objOrNull() ?: return@forEach
                val contItems = actionObj["appendContinuationItemsAction"]?.objOrNull()?.get("continuationItems")?.arrOrNull()
                    ?: actionObj["reloadContinuationItemsCommand"]?.objOrNull()?.get("continuationItems")?.arrOrNull()
                contItems?.forEach { item ->
                    item.objOrNull()?.let(::inspectNode)
                }
            }
        }

        val nextPage = nextContinuationToken?.takeIf { it.isNotBlank() }?.let { token ->
            Page(BROWSE_ENDPOINT_URL, token)
        }

        return ParsedPostsPayload(
            result = PaginatedList(items, nextPage),
            selectedTabWasPosts = selectedTabWasPosts,
            discoveredPostsTabParams = discoveredPostsTabParams,
            discoveredPostsBrowseId = discoveredPostsBrowseId
        )
    }

    private fun isPostsOrCommunityTab(tabRenderer: JsonObject): Boolean {
        val url = tabRenderer["endpoint"]?.objOrNull()
            ?.get("commandMetadata")?.objOrNull()
            ?.get("webCommandMetadata")?.objOrNull()
            ?.get("url")?.strOrNull()
            ?.substringBefore("?")
            ?.trimEnd('/')
            ?.lowercase(Locale.ROOT)
            .orEmpty()

        if (url.endsWith("/posts") || url.endsWith("/community")) {
            return true
        }

        val params = tabRenderer["endpoint"]?.objOrNull()
            ?.get("browseEndpoint")?.objOrNull()
            ?.get("params")?.strOrNull()
            .orEmpty()
        if (params == DEFAULT_POSTS_TAB_PARAMS || params.startsWith("EgVwb3N0c") || params.startsWith("Egljb21tdW5pdH")) {
            return true
        }

        val title = (tabRenderer["title"]?.strOrNull() ?: extractText(tabRenderer["title"]))
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        return title == "posts" || title == "community"
    }

    private fun containsBackstagePosts(node: JsonObject): Boolean {
        if (node.containsKey("backstagePostThreadRenderer") ||
            node.containsKey("backstagePostRenderer") ||
            node.containsKey("sharedPostRenderer")
        ) {
            return true
        }
        for ((_, value) in node) {
            when (value) {
                is JsonObject -> if (containsBackstagePosts(value)) return true
                is JsonArray -> if (value.any { it is JsonObject && containsBackstagePosts(it) }) return true
                else -> {}
            }
        }
        return false
    }

    private fun parseBackstagePostRenderer(
        postObj: JsonObject,
        fallbackChannelId: String?,
        fallbackChannelName: String?,
        fallbackAvatarUrl: String?
    ): ChannelPostItem? {
        val postId = postObj["postId"]?.strOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val authorName = extractText(postObj["authorText"])?.takeIf { it.isNotBlank() }
            ?: fallbackChannelName
            ?: "Channel"
        val authorAvatar = normalizeThumbnailUrl(pickBestThumbnailUrl(postObj["authorThumbnail"]))
            ?: fallbackAvatarUrl
        val authorChannelId = postObj["authorEndpoint"]?.objOrNull()
            ?.get("browseEndpoint")?.objOrNull()
            ?.get("browseId")?.strOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: fallbackChannelId
        val publishedTime = extractText(postObj["publishedTimeText"])?.takeIf { it.isNotBlank() }
        val contentText = extractRichPostText(postObj["contentText"]).trim()
        val likeCountText = extractText(postObj["voteCount"])?.trim()?.takeIf { it.isNotBlank() }
        val replyCountText = extractReplyCount(postObj["actionButtons"])

        val attachment = postObj["backstageAttachment"]?.objOrNull()?.let { att ->
            parseAttachment(
                attObj = att,
                fallbackUploaderName = authorName,
                fallbackChannelId = authorChannelId,
                fallbackAvatarUrl = authorAvatar
            )
        }

        if (contentText.isBlank() && attachment == null) {
            return null
        }

        return ChannelPostItem(
            id = postId,
            authorName = authorName,
            authorAvatarUrl = authorAvatar,
            authorChannelId = authorChannelId,
            publishedTime = publishedTime,
            contentText = contentText,
            likeCountText = likeCountText,
            replyCountText = replyCountText,
            attachment = attachment
        )
    }

    private fun parseSharedPostRenderer(
        sharedObj: JsonObject,
        fallbackChannelId: String?,
        fallbackChannelName: String?,
        fallbackAvatarUrl: String?
    ): ChannelPostItem? {
        val postId = sharedObj["postId"]?.strOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val authorName = extractText(sharedObj["authorText"])?.takeIf { it.isNotBlank() }
            ?: fallbackChannelName
            ?: "Channel"
        val authorAvatar = normalizeThumbnailUrl(pickBestThumbnailUrl(sharedObj["authorThumbnail"]))
            ?: fallbackAvatarUrl
        val authorChannelId = sharedObj["authorEndpoint"]?.objOrNull()
            ?.get("browseEndpoint")?.objOrNull()
            ?.get("browseId")?.strOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: fallbackChannelId
        val publishedTime = extractText(sharedObj["publishedTimeText"])?.takeIf { it.isNotBlank() }
        val contentText = extractRichPostText(sharedObj["content"]).trim()
        val originalPostObj = sharedObj["originalPost"]?.objOrNull()?.get("backstagePostRenderer")?.objOrNull()
        val originalPost = originalPostObj?.let {
            parseBackstagePostRenderer(
                postObj = it,
                fallbackChannelId = null,
                fallbackChannelName = null,
                fallbackAvatarUrl = null
            )
        }

        if (contentText.isBlank() && originalPost == null) {
            return null
        }

        return ChannelPostItem(
            id = postId,
            authorName = authorName,
            authorAvatarUrl = authorAvatar,
            authorChannelId = authorChannelId,
            publishedTime = publishedTime,
            contentText = contentText,
            likeCountText = extractText(sharedObj["voteCount"])?.trim()?.takeIf { it.isNotBlank() },
            replyCountText = extractReplyCount(sharedObj["actionButtons"]),
            attachment = null,
            sharedPost = originalPost
        )
    }

    private fun parseAttachment(
        attObj: JsonObject,
        fallbackUploaderName: String,
        fallbackChannelId: String?,
        fallbackAvatarUrl: String?
    ): ChannelPostAttachment? {
        attObj["backstageImageRenderer"]?.objOrNull()?.let { imgRenderer ->
            val (url, ratio) = extractImageAndAspectRatio(imgRenderer["image"])
            if (!url.isNullOrBlank()) {
                return ChannelPostAttachment.Images(listOf(url), ratio)
            }
        }

        attObj["postMultiImageRenderer"]?.objOrNull()?.let { multi ->
            val urls = ArrayList<String>()
            var primaryRatio = 1f
            multi["images"]?.arrOrNull()?.forEachIndexed { index, elem ->
                val imgRenderer = elem.objOrNull()?.get("backstageImageRenderer")?.objOrNull() ?: return@forEachIndexed
                val (url, ratio) = extractImageAndAspectRatio(imgRenderer["image"])
                if (!url.isNullOrBlank()) {
                    if (index == 0) primaryRatio = ratio
                    urls.add(url)
                }
            }
            if (urls.isNotEmpty()) {
                return ChannelPostAttachment.Images(urls, primaryRatio)
            }
        }

        attObj["pollRenderer"]?.objOrNull()?.let { poll ->
            val totalVotes = extractText(poll["totalVotes"])?.takeIf { it.isNotBlank() }
            val choices = poll["choices"]?.arrOrNull()?.mapNotNull { elem ->
                val c = elem.objOrNull() ?: return@mapNotNull null
                val text = extractText(c["text"])?.trim().orEmpty()
                val imageUrl = normalizeThumbnailUrl(pickBestThumbnailUrl(c["image"]))
                if (text.isBlank() && imageUrl == null) return@mapNotNull null
                val votePercentageText = (
                    extractText(c["votePercentage"])
                        ?: extractText(c["votePercentageIfSelected"])
                        ?: extractText(c["votePercentageIfNotSelected"])
                    )?.trim()?.takeIf { it.isNotBlank() }
                val voteRatio = (
                    c["voteRatio"]?.doubleValueOrNull()
                        ?: c["voteRatioIfSelected"]?.doubleValueOrNull()
                        ?: c["voteRatioIfNotSelected"]?.doubleValueOrNull()
                    )?.toFloat()?.coerceIn(0f, 1f)
                PostPollChoice(
                    text = text,
                    imageUrl = imageUrl,
                    votePercentageText = votePercentageText,
                    voteRatio = voteRatio
                )
            }.orEmpty()

            if (choices.isNotEmpty()) {
                return ChannelPostAttachment.Poll(
                    choices = choices,
                    totalVotesText = totalVotes,
                    isQuiz = false
                )
            }
        }

        attObj["quizRenderer"]?.objOrNull()?.let { quiz ->
            val totalVotes = extractText(quiz["totalVotes"])?.takeIf { it.isNotBlank() }
            val choices = quiz["choices"]?.arrOrNull()?.mapNotNull { elem ->
                val c = elem.objOrNull() ?: return@mapNotNull null
                val text = extractText(c["text"])?.trim().orEmpty()
                val imageUrl = normalizeThumbnailUrl(pickBestThumbnailUrl(c["image"]))
                if (text.isBlank() && imageUrl == null) return@mapNotNull null
                PostPollChoice(
                    text = text,
                    imageUrl = imageUrl,
                    isCorrect = c["isCorrect"]?.boolValueOrNull(),
                    explanation = extractText(c["explanation"])?.trim()?.takeIf { it.isNotBlank() }
                )
            }.orEmpty()

            if (choices.isNotEmpty()) {
                return ChannelPostAttachment.Poll(
                    choices = choices,
                    totalVotesText = totalVotes,
                    isQuiz = true
                )
            }
        }

        attObj["videoRenderer"]?.objOrNull()?.let { videoObj ->
            parseEmbeddedVideoRenderer(
                videoObj = videoObj,
                fallbackUploaderName = fallbackUploaderName,
                fallbackChannelId = fallbackChannelId,
                fallbackAvatarUrl = fallbackAvatarUrl
            )?.let { return ChannelPostAttachment.Video(it) }
        }

        (attObj["playlistRenderer"]?.objOrNull() ?: attObj["compactPlaylistRenderer"]?.objOrNull())?.let { plObj ->
            parseEmbeddedPlaylistRenderer(
                plObj = plObj,
                fallbackUploaderName = fallbackUploaderName,
                fallbackChannelId = fallbackChannelId
            )?.let { return ChannelPostAttachment.Playlist(it) }
        }

        return null
    }

    private fun parseEmbeddedVideoRenderer(
        videoObj: JsonObject,
        fallbackUploaderName: String,
        fallbackChannelId: String?,
        fallbackAvatarUrl: String?
    ): VideoItem? {
        val videoId = videoObj["videoId"]?.strOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val title = extractText(videoObj["title"])?.takeIf { it.isNotBlank() } ?: "Video"
        val uploaderName = extractText(videoObj["ownerText"])
            ?: extractText(videoObj["longBylineText"])
            ?: extractText(videoObj["shortBylineText"])
            ?: fallbackUploaderName

        val browseId = (videoObj["ownerText"] ?: videoObj["longBylineText"] ?: videoObj["shortBylineText"])
            ?.objOrNull()?.get("runs")?.arrOrNull()?.firstOrNull()?.objOrNull()
            ?.get("navigationEndpoint")?.objOrNull()
            ?.get("browseEndpoint")?.objOrNull()
            ?.get("browseId")?.strOrNull()
            ?: fallbackChannelId
        val uploaderUrl = browseId?.let { Constants.YouTube.CHANNEL_URL_PREFIX + it }

        val lengthText = extractText(videoObj["lengthText"]).orEmpty()
        val durationSec = parseDurationSeconds(lengthText)
        val viewCountText = extractText(videoObj["viewCountText"]) ?: extractText(videoObj["shortViewCountText"])
        val viewCount = parseViewCount(viewCountText)
        val uploadDate = extractText(videoObj["publishedTimeText"])

        val navEndpoint = videoObj["navigationEndpoint"]?.objOrNull()
        val webUrl = navEndpoint?.get("commandMetadata")?.objOrNull()
            ?.get("webCommandMetadata")?.objOrNull()
            ?.get("url")?.strOrNull()
            .orEmpty()
        val isLive = videoObj["badges"]?.arrOrNull()?.any { badge ->
            val style = badge.objOrNull()?.get("metadataBadgeRenderer")?.objOrNull()?.get("style")?.strOrNull()
            style?.contains("LIVE", ignoreCase = true) == true
        } == true
        val isShort = !isLive && (
            navEndpoint?.containsKey("reelWatchEndpoint") == true ||
                webUrl.contains("/shorts/", ignoreCase = true) ||
                VideoUtils.hasShortsHashtag(title)
            )
        val thumbUrl = normalizeThumbnailUrl(pickBestThumbnailUrl(videoObj["thumbnail"]))
            ?: VideoUtils.getThumbnailForList(videoId)

        return VideoItem(
            id = videoId,
            title = title,
            thumbnailUrl = thumbUrl,
            uploaderName = uploaderName,
            uploaderUrl = uploaderUrl,
            uploaderThumbnailUrl = fallbackAvatarUrl,
            viewCount = viewCount,
            duration = durationSec,
            uploadDate = uploadDate,
            isShort = isShort,
            isLive = isLive
        )
    }

    private fun parseEmbeddedPlaylistRenderer(
        plObj: JsonObject,
        fallbackUploaderName: String,
        fallbackChannelId: String?
    ): PlaylistItem? {
        val playlistId = plObj["playlistId"]?.strOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val title = extractText(plObj["title"])?.takeIf { it.isNotBlank() } ?: "Playlist"
        val thumb = normalizeThumbnailUrl(pickBestThumbnailUrl(plObj["thumbnails"]?.arrOrNull()?.firstOrNull() ?: plObj["thumbnail"]))
            .orEmpty()
        val uploaderName = extractText(plObj["shortBylineText"])
            ?: extractText(plObj["longBylineText"])
            ?: fallbackUploaderName
        val uploaderUrl = fallbackChannelId?.let { Constants.YouTube.CHANNEL_URL_PREFIX + it }
        val countText = extractText(plObj["videoCountShortText"])
            ?: extractText(plObj["videoCountText"])
            ?: plObj["videoCount"]?.strOrNull()
        val streamCount = countText?.filter { it.isDigit() }?.toLongOrNull() ?: 0L

        return PlaylistItem(
            id = playlistId,
            title = title,
            thumbnailUrl = thumb,
            uploaderName = uploaderName,
            uploaderUrl = uploaderUrl,
            streamCount = streamCount
        )
    }

    private fun extractReplyCount(actionButtonsElement: JsonElement?): String? {
        val replyButton = actionButtonsElement?.objOrNull()
            ?.get("commentActionButtonsRenderer")?.objOrNull()
            ?.get("replyButton")?.objOrNull()
            ?.get("buttonRenderer")?.objOrNull()
            ?: return null
        return extractText(replyButton["text"])?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun extractRichPostText(element: JsonElement?): String {
        val obj = element?.objOrNull() ?: return (element?.strOrNull() ?: "")
        obj["simpleText"]?.strOrNull()?.let { return it }
        val runs = obj["runs"]?.arrOrNull() ?: return ""
        val sb = StringBuilder()
        for (runElem in runs) {
            val runObj = runElem.objOrNull() ?: continue
            val rawText = runObj["text"]?.strOrNull() ?: continue
            val expanded = expandTruncatedRunUrl(rawText, runObj["navigationEndpoint"]?.objOrNull())
            sb.append(expanded)
        }
        return sb.toString()
    }

    private fun expandTruncatedRunUrl(rawText: String, navEndpoint: JsonObject?): String {
        if (navEndpoint == null) return rawText
        val looksTruncatedUrl = (rawText.startsWith("http://", ignoreCase = true) ||
            rawText.startsWith("https://", ignoreCase = true)) &&
            (rawText.endsWith("...") || rawText.endsWith("…"))

        if (!looksTruncatedUrl) return rawText

        navEndpoint["watchEndpoint"]?.objOrNull()?.get("videoId")?.strOrNull()?.takeIf { it.isNotBlank() }?.let { vid ->
            return Constants.YouTube.VIDEO_URL_PREFIX + vid
        }

        val rawEndpointUrl = navEndpoint["urlEndpoint"]?.objOrNull()?.get("url")?.strOrNull()
            ?: navEndpoint["commandMetadata"]?.objOrNull()
                ?.get("webCommandMetadata")?.objOrNull()
                ?.get("url")?.strOrNull()
            ?: return rawText

        if (rawEndpointUrl.contains("youtube.com/redirect", ignoreCase = true) && rawEndpointUrl.contains("q=")) {
            val encodedTarget = rawEndpointUrl.substringAfter("q=").substringBefore("&")
            val decoded = runCatching { URLDecoder.decode(encodedTarget, "UTF-8") }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded
        }
        return if (rawEndpointUrl.startsWith("http")) rawEndpointUrl else rawText
    }

    private fun extractText(element: JsonElement?): String? {
        if (element == null) return null
        element.strOrNull()?.let { return it }
        val obj = element.objOrNull() ?: return null
        obj["simpleText"]?.strOrNull()?.let { return it }
        obj["content"]?.strOrNull()?.let { return it }
        val runs = obj["runs"]?.arrOrNull()
        if (runs != null && runs.isNotEmpty()) {
            val combined = buildString {
                for (run in runs) {
                    append(run.objOrNull()?.get("text")?.strOrNull().orEmpty())
                }
            }
            if (combined.isNotEmpty()) return combined
        }
        return null
    }

    private fun extractImageAndAspectRatio(imageElement: JsonElement?): Pair<String?, Float> {
        val thumbnails = imageElement?.objOrNull()?.get("thumbnails")?.arrOrNull()
            ?: imageElement?.arrOrNull()
            ?: return null to 1f
        var bestUrl: String? = null
        var bestWidth = -1
        var bestHeight = -1

        for (thumb in thumbnails) {
            val obj = thumb.objOrNull() ?: continue
            val url = obj["url"]?.strOrNull()?.takeIf { it.isNotBlank() } ?: continue
            val width = obj["width"]?.intValueOrNull() ?: 0
            val height = obj["height"]?.intValueOrNull() ?: 0
            if (width >= bestWidth) {
                bestWidth = width
                bestHeight = height
                bestUrl = url
            }
        }
        val ratio = if (bestWidth > 0 && bestHeight > 0) {
            (bestWidth.toFloat() / bestHeight.toFloat()).coerceIn(0.55f, 2.2f)
        } else {
            1f
        }
        return normalizeThumbnailUrl(bestUrl) to ratio
    }

    private fun pickBestThumbnailUrl(thumbnailContainer: JsonElement?): String? {
        return extractImageAndAspectRatio(thumbnailContainer).first
    }

    private fun normalizeThumbnailUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return when {
            url.startsWith("//") -> "https:$url"
            else -> url
        }
    }

    private fun extractContinuationToken(contRenderer: JsonObject): String? {
        contRenderer["continuationEndpoint"]?.objOrNull()?.let { endpoint ->
            endpoint["continuationCommand"]?.objOrNull()?.get("token")?.strOrNull()?.let {
                if (it.isNotBlank()) return it
            }
            endpoint["commandExecutorCommand"]?.objOrNull()?.get("commands")?.arrOrNull()?.forEach { cmd ->
                cmd.objOrNull()?.get("continuationCommand")?.objOrNull()?.get("token")?.strOrNull()?.let {
                    if (it.isNotBlank()) return it
                }
            }
        }
        contRenderer["button"]?.objOrNull()
            ?.get("buttonRenderer")?.objOrNull()
            ?.get("command")?.objOrNull()
            ?.get("continuationCommand")?.objOrNull()
            ?.get("token")?.strOrNull()?.let {
                if (it.isNotBlank()) return it
            }
        return null
    }

    private fun parseDurationSeconds(text: String): Long {
        if (text.isBlank()) return 0L
        val parts = text.trim().split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            2 -> parts[0] * 60L + parts[1]
            1 -> parts[0]
            else -> 0L
        }
    }

    private fun parseViewCount(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val compact = Regex("([0-9]+(?:[.,][0-9]+)?)\\s*([KMB])", RegexOption.IGNORE_CASE).find(text)
        if (compact != null) {
            val number = compact.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return 0L
            val mult = when (compact.groupValues[2].uppercase(Locale.ROOT)) {
                "K" -> 1_000.0
                "M" -> 1_000_000.0
                "B" -> 1_000_000_000.0
                else -> 1.0
            }
            return (number * mult).toLong()
        }
        val digits = text.filter { it.isDigit() }
        return digits.toLongOrNull() ?: 0L
    }

    private fun JsonElement.objOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.arrOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.strOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.intValueOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull
    private fun JsonElement.doubleValueOrNull(): Double? = (this as? JsonPrimitive)?.doubleOrNull
    private fun JsonElement.boolValueOrNull(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull
}
