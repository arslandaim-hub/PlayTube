/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.domain.model.DurationFilter
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.SearchSort
import com.arslandaim.playtube.domain.model.UploadDateFilter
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.ByteArrayOutputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.io.encoding.Base64

/**
 * Dedicated YouTube InnerTube `/youtubei/v1/search` helper tailored for YouTube Shorts discovery.
 *
 * Why this exists alongside [org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeSearchExtractor]:
 * 1. Upstream `YoutubeSearchExtractor` skips `gridShelfViewModel` and `reelShelfRenderer` shelves,
 *    which is where YouTube places `shortsLockupViewModel` items on search pages.
 * 2. Upstream `YoutubeSearchQueryHandlerFactory` only inspects `contentFilters[0]` and ignores
 *    duration (`< 4 min`) and sort (`upload_date`, `view_count`) protobuf `sp` filters.
 *
 * Uses `NewPipe.getDownloader()` so all requests share PlayTube's OkHttp pool, IPv4 DNS,
 * proxy settings, consent cookies, and retry policy.
 */
@Singleton
open class YouTubeShortsSearchHelper @Inject constructor(
    private val initializer: NewPipeInitializer
) {
    companion object {
        private const val TAG = "YouTubeShortsSearch"
        private const val SEARCH_ENDPOINT_URL = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false"
        private const val FALLBACK_WEB_CLIENT_VERSION = "2.20260214.01.00"
        private const val PAGE_ID_FILTERED_PREFIX = "sp_filtered:"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }

    open suspend fun searchShorts(
        query: String,
        sort: SearchSort = SearchSort.RELEVANCE,
        uploadDate: UploadDateFilter = UploadDateFilter.ALL,
        page: Page? = null
    ): PaginatedList<VideoItem> {
        initializer.ensureInitialized()
        return withContext(Dispatchers.IO) {
            try {
                if (page != null) {
                    val rawToken = page.id?.removePrefix(PAGE_ID_FILTERED_PREFIX)?.trim().orEmpty()
                    if (rawToken.isBlank()) return@withContext PaginatedList(emptyList(), null)
                    val isFilteredContinuation = page.id?.startsWith(PAGE_ID_FILTERED_PREFIX) == true
                    return@withContext executeInnerTubeSearch(
                        query = query,
                        params = null,
                        continuationToken = rawToken,
                        markPageFiltered = isFilteredContinuation
                    )
                }

                val needsServerFilter = sort != SearchSort.RELEVANCE || uploadDate != UploadDateFilter.ALL
                if (needsServerFilter) {
                    val params = encodeSearchParams(
                        sort = sort,
                        uploadDate = uploadDate,
                        duration = DurationFilter.SHORT,
                        videoOnly = true
                    )
                    return@withContext executeInnerTubeSearch(
                        query = query,
                        params = params,
                        continuationToken = null,
                        markPageFiltered = true
                    )
                }

                // 1. Primary pass: unfiltered query harvests rich `gridShelfViewModel` / `reelShelfRenderer`
                //    Shorts shelves (100% genuine Shorts) plus top-level `/shorts/` videoRenderers.
                val shelfPass = executeInnerTubeSearch(
                    query = query,
                    params = null,
                    continuationToken = null,
                    markPageFiltered = false
                )
                val genuineShelfCount = shelfPass.items.count { it.isShort }
                if (genuineShelfCount >= 4) {
                    return@withContext shelfPass
                }

                // 2. Fallback pass: if a niche topic didn't render a Shorts shelf on page 1,
                //    query with YouTube's `< 4 min` video protobuf filter (`EgQQARgB`) and merge.
                val filteredParams = encodeSearchParams(
                    sort = SearchSort.RELEVANCE,
                    uploadDate = UploadDateFilter.ALL,
                    duration = DurationFilter.SHORT,
                    videoOnly = true
                )
                val filteredPass = executeInnerTubeSearch(
                    query = query,
                    params = filteredParams,
                    continuationToken = null,
                    markPageFiltered = true
                )

                val merged = (shelfPass.items + filteredPass.items).distinctBy { it.id }
                val nextPage = filteredPass.nextPage ?: shelfPass.nextPage
                PaginatedList(merged, nextPage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "InnerTube Shorts search failed for '$query': ${e.message}")
                PaginatedList(emptyList(), null)
            }
        }
    }

    private fun executeInnerTubeSearch(
        query: String,
        params: String?,
        continuationToken: String?,
        markPageFiltered: Boolean
    ): PaginatedList<VideoItem> {
        val localization = runCatching { NewPipe.getPreferredLocalization() }.getOrNull()
            ?: org.schabi.newpipe.extractor.localization.Localization.DEFAULT
        val contentCountry = runCatching { NewPipe.getPreferredContentCountry() }.getOrNull()
            ?: org.schabi.newpipe.extractor.localization.ContentCountry("US")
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
            } else {
                put("query", query)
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
            SEARCH_ENDPOINT_URL,
            headers,
            payload.toString().toByteArray(Charsets.UTF_8),
            localization
        )
        val body = response.responseBody()
        if (response.responseCode() !in 200..299 || body.isBlank()) {
            return PaginatedList(emptyList(), null)
        }
        return parseSearchResponse(body, markPageFiltered = markPageFiltered)
    }

    internal fun parseSearchResponse(
        rawJson: String,
        markPageFiltered: Boolean = false
    ): PaginatedList<VideoItem> {
        if (rawJson.isBlank()) return PaginatedList(emptyList(), null)
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return PaginatedList(emptyList(), null)

        val items = ArrayList<VideoItem>()
        val seenIds = HashSet<String>()
        var nextContinuationToken: String? = null

        fun addVideoIfUnique(item: VideoItem?) {
            if (item == null || item.id.length != 11 || item.isLive) return
            if (seenIds.add(item.id)) {
                items.add(item)
            }
        }

        fun inspectRendererNode(node: JsonObject, insideShortsShelf: Boolean = false) {
            node["continuationItemRenderer"]?.objOrNull()?.let { cont ->
                extractContinuationToken(cont)?.let { token ->
                    nextContinuationToken = token
                }
            }

            node["shortsLockupViewModel"]?.objOrNull()?.let { lockup ->
                addVideoIfUnique(parseShortsLockupViewModel(lockup))
            }

            node["reelItemRenderer"]?.objOrNull()?.let { reel ->
                addVideoIfUnique(parseReelItemRenderer(reel))
            }

            node["videoRenderer"]?.objOrNull()?.let { video ->
                addVideoIfUnique(parseVideoRenderer(video, forceShort = insideShortsShelf))
            }

            node["lockupViewModel"]?.objOrNull()?.let { lockup ->
                addVideoIfUnique(parseLockupViewModel(lockup, forceShort = insideShortsShelf))
            }

            // Nested Shorts shelves & sections
            node["gridShelfViewModel"]?.objOrNull()?.let { gridShelf ->
                val isShortsGrid = isShortsShelfHeader(gridShelf) ||
                    gridShelf["contents"]?.arrOrNull()?.any { it.objOrNull()?.containsKey("shortsLockupViewModel") == true } == true
                gridShelf["contents"]?.arrOrNull()?.forEach { child ->
                    child.objOrNull()?.let { inspectRendererNode(it, insideShortsShelf = isShortsGrid || insideShortsShelf) }
                }
            }

            node["reelShelfRenderer"]?.objOrNull()?.let { reelShelf ->
                reelShelf["items"]?.arrOrNull()?.forEach { child ->
                    child.objOrNull()?.let { inspectRendererNode(it, insideShortsShelf = true) }
                }
            }

            node["richSectionRenderer"]?.objOrNull()?.get("content")?.objOrNull()?.let { richContent ->
                richContent["richShelfRenderer"]?.objOrNull()?.let { richShelf ->
                    val isShortsRich = isShortsShelfHeader(richShelf)
                    richShelf["contents"]?.arrOrNull()?.forEach { child ->
                        child.objOrNull()?.let { inspectRendererNode(it, insideShortsShelf = isShortsRich || insideShortsShelf) }
                    }
                }
                inspectRendererNode(richContent, insideShortsShelf = insideShortsShelf)
            }

            node["richItemRenderer"]?.objOrNull()?.get("content")?.objOrNull()?.let { content ->
                inspectRendererNode(content, insideShortsShelf = insideShortsShelf)
            }

            node["itemSectionRenderer"]?.objOrNull()?.get("contents")?.arrOrNull()?.forEach { child ->
                child.objOrNull()?.let { inspectRendererNode(it, insideShortsShelf = insideShortsShelf) }
            }

            node["shelfRenderer"]?.objOrNull()?.get("content")?.objOrNull()?.let { shelfContent ->
                shelfContent["verticalListRenderer"]?.objOrNull()?.get("items")?.arrOrNull()?.forEach { child ->
                    child.objOrNull()?.let { inspectRendererNode(it, insideShortsShelf = insideShortsShelf) }
                }
                shelfContent["horizontalListRenderer"]?.objOrNull()?.get("items")?.arrOrNull()?.forEach { child ->
                    child.objOrNull()?.let { inspectRendererNode(it, insideShortsShelf = insideShortsShelf) }
                }
                shelfContent["expandedShelfContentsRenderer"]?.objOrNull()?.get("items")?.arrOrNull()?.forEach { child ->
                    child.objOrNull()?.let { inspectRendererNode(it, insideShortsShelf = insideShortsShelf) }
                }
            }
        }

        // 1. Initial search page layout
        val primarySections = root["contents"]?.objOrNull()
            ?.get("twoColumnSearchResultsRenderer")?.objOrNull()
            ?.get("primaryContents")?.objOrNull()
            ?.get("sectionListRenderer")?.objOrNull()
            ?.get("contents")?.arrOrNull()
            ?: root["contents"]?.objOrNull()
                ?.get("sectionListRenderer")?.objOrNull()
                ?.get("contents")?.arrOrNull()

        primarySections?.forEach { section ->
            section.objOrNull()?.let { inspectRendererNode(it) }
        }

        // 2. Continuation search page layout
        root["onResponseReceivedCommands"]?.arrOrNull()?.forEach { cmd ->
            val cmdObj = cmd.objOrNull() ?: return@forEach
            val contItems = cmdObj["appendContinuationItemsAction"]?.objOrNull()?.get("continuationItems")?.arrOrNull()
                ?: cmdObj["reloadContinuationItemsCommand"]?.objOrNull()?.get("continuationItems")?.arrOrNull()
            contItems?.forEach { item ->
                item.objOrNull()?.let { inspectRendererNode(it) }
            }
        }

        val nextPage = nextContinuationToken?.takeIf { it.isNotBlank() }?.let { token ->
            val pageId = if (markPageFiltered) "$PAGE_ID_FILTERED_PREFIX$token" else token
            Page(SEARCH_ENDPOINT_URL, pageId)
        }

        return PaginatedList(items, nextPage)
    }

    private fun parseShortsLockupViewModel(lockup: JsonObject): VideoItem? {
        if (lockup.containsKey("adBadge")) return null
        val entityId = lockup["entityId"]?.strOrNull().orEmpty()
        if (entityId.contains("ad-", ignoreCase = true) || entityId.startsWith("ad_")) return null

        val innertubeCmd = lockup["onTap"]?.objOrNull()?.get("innertubeCommand")?.objOrNull()
        if (innertubeCmd?.containsKey("adsControlFlowOpportunityReceivedCommand") == true) return null

        val cmdUrl = innertubeCmd
            ?.get("commandMetadata")?.objOrNull()
            ?.get("webCommandMetadata")?.objOrNull()
            ?.get("url")?.strOrNull()

        val videoId = innertubeCmd
            ?.get("reelWatchEndpoint")?.objOrNull()
            ?.get("videoId")?.strOrNull()
            ?.takeIf { it.length == 11 }
            ?: VideoUtils.extractVideoId(cmdUrl).takeIf { it.length == 11 }
            ?: entityId.substringAfterLast("shorts-shelf-item-", "").takeIf { it.length == 11 }
            ?: return null

        val overlayMeta = lockup["overlayMetadata"]?.objOrNull()
        val primaryTitle = overlayMeta?.get("primaryText")?.objOrNull()?.get("content")?.strOrNull()
        val accessibilityText = lockup["accessibilityText"]?.strOrNull()
        val title = primaryTitle?.takeIf { it.isNotBlank() }
            ?: cleanShortsAccessibilityTitle(accessibilityText)
            ?: "Short"

        val secondaryViewsText = overlayMeta?.get("secondaryText")?.objOrNull()?.get("content")?.strOrNull()
        val viewCount = parseViewCountText(secondaryViewsText ?: accessibilityText)

        val thumbnailUrl = extractBestThumbnailUrl(lockup["thumbnail"])
            ?: extractBestThumbnailUrl(lockup["thumbnailViewModel"])
            ?: VideoUtils.getShortVerticalThumbnailUrl(videoId)

        return VideoItem(
            id = videoId,
            title = title,
            thumbnailUrl = thumbnailUrl,
            uploaderName = "",
            uploaderUrl = "",
            uploaderThumbnailUrl = null,
            viewCount = viewCount,
            subscriberCount = null,
            uploadDate = "",
            rawUploadDate = null,
            duration = -1L,
            isShort = true,
            isLive = false
        )
    }

    private fun parseReelItemRenderer(reel: JsonObject): VideoItem? {
        val videoId = reel["videoId"]?.strOrNull()?.takeIf { it.length == 11 }
            ?: reel["navigationEndpoint"]?.objOrNull()
                ?.get("reelWatchEndpoint")?.objOrNull()
                ?.get("videoId")?.strOrNull()?.takeIf { it.length == 11 }
            ?: return null

        val title = extractText(reel["headline"]).ifBlank { "Short" }
        val viewCount = parseViewCountText(extractText(reel["viewCountText"]))
        val thumbnailUrl = extractBestThumbnailUrl(reel["thumbnail"])
            ?: VideoUtils.getShortVerticalThumbnailUrl(videoId)

        return VideoItem(
            id = videoId,
            title = title,
            thumbnailUrl = thumbnailUrl,
            uploaderName = "",
            uploaderUrl = "",
            uploaderThumbnailUrl = null,
            viewCount = viewCount,
            subscriberCount = null,
            uploadDate = "",
            rawUploadDate = null,
            duration = -1L,
            isShort = true,
            isLive = false
        )
    }

    private fun parseVideoRenderer(video: JsonObject, forceShort: Boolean): VideoItem? {
        val videoId = video["videoId"]?.strOrNull()?.takeIf { it.length == 11 } ?: return null
        if (video.containsKey("upcomingEventData")) return null

        // Check live badges and overlays
        val isLiveBadge = video["badges"]?.arrOrNull()?.any { badge ->
            val style = badge.objOrNull()?.get("metadataBadgeRenderer")?.objOrNull()?.get("style")?.strOrNull()
            style != null && style.contains("LIVE", ignoreCase = true)
        } == true

        var hasShortsOverlayStyle = false
        var overlayDurationText: String? = null
        var isLiveOverlay = false

        video["thumbnailOverlays"]?.arrOrNull()?.forEach { overlay ->
            val timeStatus = overlay.objOrNull()?.get("thumbnailOverlayTimeStatusRenderer")?.objOrNull()
            if (timeStatus != null) {
                val style = timeStatus["style"]?.strOrNull()
                if (style.equals("SHORTS", ignoreCase = true)) {
                    hasShortsOverlayStyle = true
                } else if (style.equals("LIVE", ignoreCase = true)) {
                    isLiveOverlay = true
                }
                if (overlayDurationText == null) {
                    overlayDurationText = extractText(timeStatus["text"]).takeIf { it.isNotBlank() }
                }
            }
        }

        if (isLiveBadge || isLiveOverlay) return null

        val navEndpoint = video["navigationEndpoint"]?.objOrNull()
        val hasReelEndpoint = navEndpoint?.containsKey("reelWatchEndpoint") == true
        val webMeta = navEndpoint?.get("commandMetadata")?.objOrNull()?.get("webCommandMetadata")?.objOrNull()
        val navUrl = webMeta?.get("url")?.strOrNull().orEmpty()
        val webPageType = webMeta?.get("webPageType")?.strOrNull().orEmpty()

        val title = extractText(video["title"]).ifBlank { "Short" }
        val lengthText = extractText(video["lengthText"]).ifBlank { overlayDurationText.orEmpty() }
        val duration = parseDurationSeconds(lengthText)

        val ownerNode = video["ownerText"] ?: video["longBylineText"] ?: video["shortBylineText"]
        val uploaderName = extractText(ownerNode)
        val uploaderUrl = extractNavigationUrl(ownerNode)
        val uploaderAvatar = extractBestThumbnailUrl(
            video["channelThumbnailSupportedRenderers"]?.objOrNull()
                ?.get("channelThumbnailWithLinkRenderer")?.objOrNull()
                ?.get("thumbnail")
        ) ?: extractBestThumbnailUrl(video["channelThumbnail"])

        val viewCountText = extractText(video["viewCountText"]).ifBlank { extractText(video["shortViewCountText"]) }
        val viewCount = parseViewCountText(viewCountText)
        val uploadDate = extractText(video["publishedTimeText"])
        val rawUploadDate = VideoUtils.parseTextualUploadDate(uploadDate).takeIf { it > 0L }

        val isShort = forceShort ||
            hasReelEndpoint ||
            hasShortsOverlayStyle ||
            webPageType.equals("WEB_PAGE_TYPE_SHORTS", ignoreCase = true) ||
            navUrl.contains("/shorts/", ignoreCase = true) ||
            title.contains("#shorts", ignoreCase = true) ||
            title.contains("#short", ignoreCase = true) ||
            title.contains("#ytshorts", ignoreCase = true) ||
            (duration in 1L..60L && title.contains("short", ignoreCase = true))

        val thumbnailUrl = if (isShort) {
            extractBestThumbnailUrl(video["thumbnail"]) ?: VideoUtils.getThumbnailForList(videoId)
        } else {
            VideoUtils.getThumbnailForList(videoId)
        }

        return VideoItem(
            id = videoId,
            title = title,
            thumbnailUrl = thumbnailUrl,
            uploaderName = uploaderName,
            uploaderUrl = uploaderUrl,
            uploaderThumbnailUrl = uploaderAvatar,
            viewCount = viewCount,
            subscriberCount = null,
            uploadDate = uploadDate,
            rawUploadDate = rawUploadDate,
            duration = duration,
            isShort = isShort,
            isLive = false
        )
    }

    private fun parseLockupViewModel(lockup: JsonObject, forceShort: Boolean): VideoItem? {
        val contentType = lockup["contentType"]?.strOrNull().orEmpty()
        if (contentType.contains("PLAYLIST", ignoreCase = true) ||
            contentType.contains("CHANNEL", ignoreCase = true) ||
            contentType.contains("PODCAST", ignoreCase = true)
        ) {
            return null
        }

        val tapCmd = lockup["rendererContext"]?.objOrNull()
            ?.get("commandContext")?.objOrNull()
            ?.get("onTap")?.objOrNull()
            ?.get("innertubeCommand")?.objOrNull()
        val hasReelEndpoint = tapCmd?.containsKey("reelWatchEndpoint") == true
        val webMeta = tapCmd?.get("commandMetadata")?.objOrNull()?.get("webCommandMetadata")?.objOrNull()
        val navUrl = webMeta?.get("url")?.strOrNull().orEmpty()
        val webPageType = webMeta?.get("webPageType")?.strOrNull().orEmpty()

        val videoId = lockup["contentId"]?.strOrNull()?.takeIf { it.length == 11 }
            ?: tapCmd?.get("reelWatchEndpoint")?.objOrNull()?.get("videoId")?.strOrNull()?.takeIf { it.length == 11 }
            ?: VideoUtils.extractVideoId(navUrl).takeIf { it.length == 11 }
            ?: return null

        val thumbVm = lockup["contentImage"]?.objOrNull()?.get("thumbnailViewModel")?.objOrNull()
        var duration = -1L
        var hasShortsBadge = false
        var isLive = false

        thumbVm?.get("overlays")?.arrOrNull()?.forEach { overlay ->
            val badges = overlay.objOrNull()
                ?.get("thumbnailOverlayBadgeViewModel")?.objOrNull()
                ?.get("thumbnailBadges")?.arrOrNull()
            badges?.forEach { badge ->
                val badgeVm = badge.objOrNull()?.get("thumbnailBadgeViewModel")?.objOrNull() ?: return@forEach
                val badgeStyle = badgeVm["badgeStyle"]?.strOrNull().orEmpty()
                val badgeText = badgeVm["text"]?.strOrNull().orEmpty()
                if (badgeStyle.contains("LIVE", ignoreCase = true) || badgeText.equals("LIVE", ignoreCase = true)) {
                    isLive = true
                } else if (badgeText.equals("SHORTS", ignoreCase = true)) {
                    hasShortsBadge = true
                } else if (duration < 0L) {
                    val parsed = parseDurationSeconds(badgeText)
                    if (parsed > 0L) duration = parsed
                }
            }
        }
        if (isLive) return null

        val metaVm = lockup["metadata"]?.objOrNull()?.get("lockupMetadataViewModel")?.objOrNull()
        val title = metaVm?.get("title")?.objOrNull()?.get("content")?.strOrNull().orEmpty().ifBlank { "Short" }

        var uploaderName = ""
        var viewCount = 0L
        var uploadDate = ""
        val rows = metaVm?.get("metadata")?.objOrNull()
            ?.get("contentMetadataViewModel")?.objOrNull()
            ?.get("metadataRows")?.arrOrNull()
        rows?.forEachIndexed { rowIdx, row ->
            val parts = row.objOrNull()?.get("metadataParts")?.arrOrNull() ?: return@forEachIndexed
            parts.forEachIndexed { partIdx, part ->
                val text = part.objOrNull()?.get("text")?.objOrNull()?.get("content")?.strOrNull().orEmpty()
                if (text.isBlank()) return@forEachIndexed
                when {
                    rowIdx == 0 && partIdx == 0 && !text.contains("views", ignoreCase = true) -> uploaderName = text
                    text.contains("view", ignoreCase = true) -> viewCount = parseViewCountText(text)
                    text.contains("ago", ignoreCase = true) || text.contains("yesterday", ignoreCase = true) -> uploadDate = text
                }
            }
        }

        val isShort = forceShort ||
            hasReelEndpoint ||
            hasShortsBadge ||
            webPageType.equals("WEB_PAGE_TYPE_SHORTS", ignoreCase = true) ||
            navUrl.contains("/shorts/", ignoreCase = true) ||
            title.contains("#shorts", ignoreCase = true) ||
            title.contains("#short", ignoreCase = true) ||
            title.contains("#ytshorts", ignoreCase = true) ||
            (duration in 1L..60L && title.contains("short", ignoreCase = true))

        val thumbnailUrl = extractBestThumbnailUrl(thumbVm)
            ?: VideoUtils.getThumbnailForList(videoId)

        return VideoItem(
            id = videoId,
            title = title,
            thumbnailUrl = thumbnailUrl,
            uploaderName = uploaderName,
            uploaderUrl = "",
            uploaderThumbnailUrl = null,
            viewCount = viewCount,
            subscriberCount = null,
            uploadDate = uploadDate,
            rawUploadDate = VideoUtils.parseTextualUploadDate(uploadDate).takeIf { it > 0L },
            duration = duration,
            isShort = isShort,
            isLive = false
        )
    }

    private fun extractContinuationToken(continuationItemRenderer: JsonObject): String? {
        val endpoint = continuationItemRenderer["continuationEndpoint"]?.objOrNull() ?: return null
        endpoint["continuationCommand"]?.objOrNull()?.get("token")?.strOrNull()?.takeIf { it.isNotBlank() }?.let {
            return it
        }
        val commands = endpoint["commandExecutorCommand"]?.objOrNull()?.get("commands")?.arrOrNull()
        commands?.forEach { cmd ->
            val token = cmd.objOrNull()?.get("continuationCommand")?.objOrNull()?.get("token")?.strOrNull()
            if (!token.isNullOrBlank()) return token
        }
        return null
    }

    private fun isShortsShelfHeader(shelf: JsonObject): Boolean {
        val headerText = shelf["header"]?.objOrNull()
            ?.get("sectionHeaderViewModel")?.objOrNull()
            ?.get("headline")?.objOrNull()
            ?.get("content")?.strOrNull()
            ?: extractText(shelf["title"])
        return headerText.contains("Shorts", ignoreCase = true)
    }

    private fun extractText(element: JsonElement?): String {
        val obj = element?.objOrNull() ?: return ""
        obj["simpleText"]?.strOrNull()?.let { return it }
        obj["content"]?.strOrNull()?.let { return it }
        val runs = obj["runs"]?.arrOrNull() ?: return ""
        if (runs.isEmpty()) return ""
        val sb = StringBuilder()
        runs.forEach { run ->
            run.objOrNull()?.get("text")?.strOrNull()?.let { sb.append(it) }
        }
        return sb.toString()
    }

    private fun extractNavigationUrl(element: JsonElement?): String {
        val runs = element?.objOrNull()?.get("runs")?.arrOrNull() ?: return ""
        for (run in runs) {
            val nav = run.objOrNull()?.get("navigationEndpoint")?.objOrNull() ?: continue
            val webUrl = nav["commandMetadata"]?.objOrNull()
                ?.get("webCommandMetadata")?.objOrNull()
                ?.get("url")?.strOrNull()
            if (!webUrl.isNullOrBlank()) {
                return normalizeYouTubeUrl(webUrl)
            }
            val browseId = nav["browseEndpoint"]?.objOrNull()?.get("browseId")?.strOrNull()
            if (!browseId.isNullOrBlank() && browseId.startsWith("UC")) {
                return Constants.YouTube.CHANNEL_URL_PREFIX + browseId
            }
        }
        return ""
    }

    private fun extractBestThumbnailUrl(element: JsonElement?): String? {
        val obj = element?.objOrNull() ?: return null
        val sources = obj["sources"]?.arrOrNull()
            ?: obj["thumbnails"]?.arrOrNull()
            ?: obj["image"]?.objOrNull()?.get("sources")?.arrOrNull()
            ?: obj["thumbnailViewModel"]?.objOrNull()?.get("image")?.objOrNull()?.get("sources")?.arrOrNull()
            ?: return null

        var bestUrl: String? = null
        var bestScore = -1
        for (item in sources) {
            val thumb = item.objOrNull() ?: continue
            val rawUrl = thumb["url"]?.strOrNull()?.takeIf { it.isNotBlank() } ?: continue
            val w = thumb["width"]?.intValueOrNull() ?: 0
            val h = thumb["height"]?.intValueOrNull() ?: 0
            val score = maxOf(w, h)
            if (score >= bestScore) {
                bestScore = score
                bestUrl = normalizeThumbnailUrl(rawUrl)
            }
        }
        return bestUrl
    }

    private fun normalizeThumbnailUrl(url: String): String {
        return when {
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> "${Constants.YouTube.BASE_URL}$url"
            else -> url
        }
    }

    private fun normalizeYouTubeUrl(url: String): String {
        return when {
            url.startsWith("http://") || url.startsWith("https://") -> url
            url.startsWith("/") -> "${Constants.YouTube.BASE_URL}$url"
            else -> "${Constants.YouTube.BASE_URL}/$url"
        }
    }

    private fun cleanShortsAccessibilityTitle(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val withoutSuffix = raw
            .replace(Regex("\\s*-\\s*play Short$", RegexOption.IGNORE_CASE), "")
            .trim()
        // Strip trailing ", 1.2M views" if present
        val cleaned = withoutSuffix.replace(
            Regex(",\\s*[0-9.,]+\\s*[KMB]?\\s*views?$", RegexOption.IGNORE_CASE),
            ""
        ).trim()
        return cleaned.takeIf { it.isNotBlank() }
    }

    internal fun parseDurationSeconds(text: String?): Long {
        if (text.isNullOrBlank()) return -1L
        val cleaned = text.trim()
        if (cleaned.equals("SHORTS", ignoreCase = true)) return -1L
        val parts = cleaned.split(":").map { it.trim().toLongOrNull() ?: return -1L }
        return when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> -1L
        }
    }

    internal fun parseViewCountText(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val lower = text.lowercase(Locale.US)
        if (lower.contains("no view")) return 0L

        val compactMatch = Regex("([0-9]+(?:[.,][0-9]+)?)\\s*([kmb])\\b", RegexOption.IGNORE_CASE)
            .find(text)
        if (compactMatch != null) {
            val number = compactMatch.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return 0L
            val multiplier = when (compactMatch.groupValues[2].lowercase(Locale.US)) {
                "b" -> 1_000_000_000.0
                "m" -> 1_000_000.0
                "k" -> 1_000.0
                else -> 1.0
            }
            return (number * multiplier).toLong()
        }

        val digitsMatch = Regex("([0-9][0-9,.]*)\\s*view", RegexOption.IGNORE_CASE).find(text)
            ?: Regex("^([0-9][0-9,]*)$").find(text.trim())
        if (digitsMatch != null) {
            val digitsOnly = digitsMatch.groupValues[1].filter { it.isDigit() }
            return digitsOnly.toLongOrNull() ?: 0L
        }
        return 0L
    }

    /**
     * Encodes YouTube's InnerTube search `params` (`sp`) protobuf message for sort, upload date,
     * video-only type, and duration (`< 4 min`).
     */
    internal fun encodeSearchParams(
        sort: SearchSort,
        uploadDate: UploadDateFilter,
        duration: DurationFilter,
        videoOnly: Boolean
    ): String? {
        val sortCode = when (sort) {
            SearchSort.RELEVANCE -> null
            SearchSort.RATING -> 1
            SearchSort.UPLOAD_DATE -> 2
            SearchSort.VIEW_COUNT -> 3
        }
        val uploadDateCode = when (uploadDate) {
            UploadDateFilter.ALL -> null
            UploadDateFilter.LAST_HOUR -> 1
            UploadDateFilter.TODAY -> 2
            UploadDateFilter.THIS_WEEK -> 3
            UploadDateFilter.THIS_MONTH -> 4
            UploadDateFilter.THIS_YEAR -> 5
        }
        val durationCode = when (duration) {
            DurationFilter.ALL -> null
            DurationFilter.SHORT -> 1
            DurationFilter.LONG -> 2
            DurationFilter.MEDIUM -> 3
        }
        val typeCode = if (videoOnly) 1 else null

        if (sortCode == null && uploadDateCode == null && durationCode == null && typeCode == null) {
            return null
        }

        val filterBytes = ByteArrayOutputStream()
        if (uploadDateCode != null) {
            filterBytes.write(0x08) // field 1: upload_date
            filterBytes.write(uploadDateCode)
        }
        if (typeCode != null) {
            filterBytes.write(0x10) // field 2: type (1 = video)
            filterBytes.write(typeCode)
        }
        if (durationCode != null) {
            filterBytes.write(0x18) // field 3: duration (1 = short < 4m)
            filterBytes.write(durationCode)
        }

        val outer = ByteArrayOutputStream()
        if (sortCode != null) {
            outer.write(0x08) // outer field 1: sort_by
            outer.write(sortCode)
        }
        val sub = filterBytes.toByteArray()
        if (sub.isNotEmpty()) {
            outer.write(0x12) // outer field 2: filters message
            outer.write(sub.size)
            outer.write(sub)
        }

        val encoded = outer.toByteArray()
        if (encoded.isEmpty()) return null
        return Base64.encode(encoded)
    }

    private fun JsonElement.objOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.arrOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.strOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.intValueOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull
}
