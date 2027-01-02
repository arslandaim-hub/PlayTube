/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network.music

import com.arslandaim.playtube.data.network.ClientGateTracker
import com.arslandaim.playtube.di.ExtractorHttpClient
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.music.MusicCollectionDetail
import com.arslandaim.playtube.domain.model.music.MusicCollectionItem
import com.arslandaim.playtube.domain.model.music.MusicCollectionType
import com.arslandaim.playtube.domain.model.music.MusicLyrics
import com.arslandaim.playtube.domain.model.music.MusicMoodChip
import com.arslandaim.playtube.domain.model.music.MusicNextResult
import com.arslandaim.playtube.domain.model.music.MusicSearchFilter
import com.arslandaim.playtube.domain.model.music.MusicSearchResult
import com.arslandaim.playtube.domain.model.music.MusicShelf
import com.arslandaim.playtube.domain.model.music.MusicShelfLayout
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dedicated YouTube Music InnerTube (`WEB_REMIX`) client.
 * Completely isolated from PlayTube's video player / video recommendation pipeline.
 */
@Singleton
class YouTubeMusicClient @Inject constructor(
    @ExtractorHttpClient private val httpClient: OkHttpClient,
    private val clientGateTracker: ClientGateTracker
) {
    internal constructor(httpClient: OkHttpClient) : this(httpClient, ClientGateTracker())

    enum class DirectAudioProfile(
        val gateKey: String,
        val clientName: String,
        val clientNameId: String,
        val clientVersion: String,
        val userAgent: String
    ) {
        ANDROID_VR(
            gateKey = "ANDROID_VR",
            clientName = VR_CLIENT_NAME,
            clientNameId = VR_CLIENT_NAME_ID,
            clientVersion = VR_CLIENT_VERSION,
            userAgent = VR_USER_AGENT
        ),
        IOS_PRODUCER(
            gateKey = "IOS_PRODUCER",
            clientName = IOS_PRODUCER_CLIENT_NAME,
            clientNameId = IOS_PRODUCER_CLIENT_NAME_ID,
            clientVersion = IOS_PRODUCER_CLIENT_VERSION,
            userAgent = Constants.IOS_PRODUCER_USER_AGENT
        )
    }
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    data class DirectAudioResult(
        val streams: List<StreamItem>,
        val durationMs: Long,
        val userAgent: String
    )

    data class HomeFeedResponse(
        val shelves: List<MusicShelf>,
        val moodChips: List<MusicMoodChip>
    )

    fun fetchHomeShelves(moodParams: String? = null, countryCode: String = defaultCountry()): List<MusicShelf> {
        val body = post("browse", buildBrowsePayload("FEmusic_home", moodParams, countryCode)) ?: return emptyList()
        return parseBrowseShelves(body)
    }

    fun fetchHomeFeed(moodParams: String? = null, countryCode: String = defaultCountry()): HomeFeedResponse {
        val body = post("browse", buildBrowsePayload("FEmusic_home", moodParams, countryCode))
            ?: return HomeFeedResponse(emptyList(), emptyList())
        return HomeFeedResponse(
            shelves = parseBrowseShelves(body),
            moodChips = parseHomeMoodChips(body)
        )
    }

    /**
     * Lightweight audio-only stream resolution via InnerTube `/player` (`ANDROID_VR` or `IOS_PRODUCER`).
     * Resolves direct adaptive audio URLs in ~200-350ms without scraping full video pages,
     * subtitles, comments, or related videos. Returns null when unavailable so callers can
     * race secondary profiles or fall back to full extractor resolution.
     */
    fun fetchDirectAudioStreams(
        videoId: String,
        countryCode: String = defaultCountry(),
        profile: DirectAudioProfile = DirectAudioProfile.ANDROID_VR
    ): DirectAudioResult? {
        if (videoId.isBlank()) return null
        val lang = Locale.getDefault().language.ifBlank { "en" }
        val gl = countryCode.uppercase(Locale.ROOT).ifBlank { "US" }
        val payload = buildJsonObject {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", profile.clientName)
                    put("clientVersion", profile.clientVersion)
                    when (profile) {
                        DirectAudioProfile.ANDROID_VR -> {
                            put("deviceMake", "Oculus")
                            put("deviceModel", "Quest 3")
                            put("osName", "Android")
                            put("osVersion", "12L")
                            put("androidSdkVersion", 32)
                        }
                        DirectAudioProfile.IOS_PRODUCER -> {
                            put("deviceMake", "Apple")
                            put("deviceModel", "iPhone16,2")
                            put("osName", "iPhone")
                            put("osVersion", "18.3.2.22D82")
                        }
                    }
                    put("hl", lang)
                    put("gl", gl)
                }
            }
        }.toString()

        val request = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", profile.userAgent)
            .header("X-YouTube-Client-Name", profile.clientNameId)
            .header("X-YouTube-Client-Version", profile.clientVersion)
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val body = runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    clientGateTracker.recordFailure(profile.gateKey, response.code)
                    return null
                }
                response.body.string()
            }
        }.onFailure { e ->
            PTLog.w(TAG, "Direct audio /player (${profile.gateKey}) failed for $videoId: ${e.message}")
        }.getOrNull() ?: return null

        val parsed = parseDirectAudioStreams(body, profile.userAgent)
        if (parsed != null) {
            clientGateTracker.recordSuccess(profile.gateKey)
        }
        return parsed
    }

    internal fun orderedDirectAudioProfiles(): List<DirectAudioProfile> {
        return DirectAudioProfile.entries.sortedByDescending { clientGateTracker.isClientHealthy(it.gateKey) }
    }

    internal fun parseDirectAudioStreams(
        jsonBody: String,
        userAgent: String = VR_USER_AGENT
    ): DirectAudioResult? {
        val root = parseRootObject(jsonBody) ?: return null
        val status = root.obj("playabilityStatus")?.str("status")
        if (!status.equals("OK", ignoreCase = true)) return null

        var durationMs = (root.obj("videoDetails")?.str("lengthSeconds")?.toLongOrNull() ?: 0L) * 1000L
        val adaptiveFormats = root.obj("streamingData")?.get("adaptiveFormats") as? JsonArray ?: return null

        val audioStreams = mutableListOf<StreamItem>()
        for (entry in adaptiveFormats) {
            val fmt = entry as? JsonObject ?: continue
            val url = fmt.str("url")?.takeIf { it.isNotBlank() } ?: continue
            // Skip YouTube OTF segmented manifests that cannot be played as direct byte-range files
            if (url.contains("source=yt_otf", ignoreCase = true)) continue
            val mimeType = fmt.str("mimeType").orEmpty()
            if (!mimeType.startsWith("audio/", ignoreCase = true)) continue
            val bitrate = fmt.intOrParsed("averageBitrate")
                ?: fmt.intOrParsed("bitrate")
                ?: 128_000
            val format = if (mimeType.contains("webm", ignoreCase = true)) "WEBMA" else "M4A"
            val kbps = if (bitrate > 1000) bitrate / 1000 else bitrate
            val itag = fmt.intOrParsed("itag") ?: -1
            val contentLength = fmt.longOrParsed("contentLength") ?: -1L
            val approxDur = fmt.longOrParsed("approxDurationMs") ?: 0L
            if (approxDur > durationMs) durationMs = approxDur

            val audioTrack = fmt.obj("audioTrack")
            val isDefaultTrack = (audioTrack?.get("audioIsDefault") as? JsonPrimitive)?.contentOrNull
                ?.let { it.equals("true", ignoreCase = true) }
                ?: true
            val trackDisplayName = audioTrack?.str("displayName").orEmpty()
            val isDubbedOrDescriptive = !isDefaultTrack && (
                trackDisplayName.contains("dubbed", ignoreCase = true) ||
                    trackDisplayName.contains("descriptive", ignoreCase = true)
                )
            val trackType = when {
                isDefaultTrack -> "ORIGINAL"
                isDubbedOrDescriptive -> "DUBBED"
                else -> "ALTERNATE"
            }
            val langTag = audioTrack?.str("id")?.substringBefore('.')?.takeIf { it.isNotBlank() }

            audioStreams.add(
                StreamItem(
                    url = url,
                    quality = "${kbps}kbps",
                    format = format,
                    size = contentLength,
                    isAdaptive = true,
                    languageTag = langTag,
                    trackType = trackType,
                    clientUserAgent = userAgent,
                    bitrate = bitrate,
                    codec = mimeType.substringAfter("codecs=\"", "").substringBefore("\"").ifBlank { null },
                    mimeType = mimeType.substringBefore(';').trim(),
                    itag = itag
                )
            )
        }
        if (audioStreams.isEmpty()) return null
        return DirectAudioResult(
            streams = audioStreams,
            durationMs = durationMs,
            userAgent = userAgent
        )
    }

    internal fun parseHomeMoodChips(jsonBody: String): List<MusicMoodChip> {
        val root = parseRootObject(jsonBody) ?: return emptyList()
        val chips = mutableListOf<MusicMoodChip>()
        val seen = HashSet<String>()
        val renderers = collectAllObjects(root, setOf("chipCloudChipRenderer"))
        for (chip in renderers) {
            val label = extractRunsText(chip.obj("text"))?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val endpoint = chip.obj("navigationEndpoint")?.obj("browseEndpoint") ?: continue
            val browseId = endpoint.str("browseId")
            val params = endpoint.str("params")?.takeIf { it.isNotBlank() } ?: continue
            if (browseId != null && !browseId.equals("FEmusic_home", ignoreCase = true)) continue
            val key = label.lowercase(Locale.ROOT)
            if (seen.add(key)) {
                chips.add(
                    MusicMoodChip(
                        id = key.replace(Regex("[^a-z0-9]+"), "_").trim('_'),
                        label = label,
                        params = params,
                        query = "$label music songs"
                    )
                )
            }
        }
        return chips
    }

    fun fetchExploreShelves(countryCode: String = defaultCountry()): List<MusicShelf> {
        val exploreBody = post("browse", buildBrowsePayload("FEmusic_explore", null, countryCode))
        val exploreShelves = exploreBody?.let { parseBrowseShelves(it) }.orEmpty()
        val chartsBody = post("browse", buildBrowsePayload("FEmusic_charts", null, countryCode))
        val chartShelves = chartsBody?.let { parseBrowseShelves(it) }.orEmpty()
        return (exploreShelves + chartShelves).distinctBy { it.title.lowercase(Locale.ROOT) }
    }

    fun search(
        query: String,
        filter: MusicSearchFilter = MusicSearchFilter.ALL,
        countryCode: String = defaultCountry()
    ): MusicSearchResult {
        if (query.isBlank()) return MusicSearchResult()
        val payload = buildJsonObject {
            put("query", query.trim())
            filter.ytmParams?.let { put("params", it) }
            putClientContext(countryCode)
        }.toString()
        val body = post("search", payload) ?: return MusicSearchResult()
        return parseSearchResult(body)
    }

    fun fetchSearchSuggestions(query: String, countryCode: String = defaultCountry()): List<String> {
        if (query.isBlank()) return emptyList()
        val payload = buildJsonObject {
            put("input", query.trim())
            putClientContext(countryCode)
        }.toString()
        val body = post("music/get_search_suggestions", payload) ?: return emptyList()
        return parseSearchSuggestions(body)
    }

    /**
     * Queries YouTube Music's real `/next` endpoint (`RDAMVM<videoId>`) to retrieve
     * Radio / Up Next song suggestions plus Lyrics & Related tab browseIds.
     */
    fun fetchNext(
        videoId: String,
        playlistId: String? = null,
        countryCode: String = defaultCountry()
    ): MusicNextResult {
        if (videoId.isBlank()) return MusicNextResult()
        val targetPlaylist = playlistId?.takeIf { it.isNotBlank() } ?: "RDAMVM$videoId"
        val payload = buildJsonObject {
            put("videoId", videoId)
            put("playlistId", targetPlaylist)
            put("isAudioOnly", true)
            put("enablePersistentPlaylistPanel", true)
            put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
            putClientContext(countryCode)
        }.toString()
        val body = post("next", payload) ?: return MusicNextResult()
        return parseNextResult(body)
    }

    fun fetchLyrics(lyricsBrowseId: String, countryCode: String = defaultCountry()): MusicLyrics? {
        if (lyricsBrowseId.isBlank()) return null
        val body = post("browse", buildBrowsePayload(lyricsBrowseId, null, countryCode)) ?: return null
        return parseLyrics(body)
    }

    fun fetchRelated(relatedBrowseId: String, countryCode: String = defaultCountry()): List<MusicShelf> {
        if (relatedBrowseId.isBlank()) return emptyList()
        val body = post("browse", buildBrowsePayload(relatedBrowseId, null, countryCode)) ?: return emptyList()
        return parseBrowseShelves(body)
    }

    fun fetchCollectionDetail(
        rawBrowseId: String,
        fallbackTitle: String = "",
        fallbackType: MusicCollectionType = MusicCollectionType.ALBUM,
        countryCode: String = defaultCountry()
    ): MusicCollectionDetail? {
        if (rawBrowseId.isBlank()) return null
        val browseId = normalizeBrowseId(rawBrowseId, fallbackType)
        val body = post("browse", buildBrowsePayload(browseId, null, countryCode)) ?: return null
        return parseCollectionDetail(body, browseId, fallbackTitle, fallbackType)
    }

    // --- Parsing helpers (internal for JVM unit tests) ---

    internal fun parseBrowseShelves(jsonBody: String): List<MusicShelf> {
        val root = parseRootObject(jsonBody) ?: return emptyList()
        val shelves = mutableListOf<MusicShelf>()

        val sectionContainers = collectAllObjects(root, setOf("musicCarouselShelfRenderer", "musicShelfRenderer"))
        for ((index, container) in sectionContainers.withIndex()) {
            val title = extractShelfTitle(container) ?: continue
            val subtitle = extractShelfSubtitle(container)
            val contents = container["contents"] as? JsonArray ?: continue

            val tracks = mutableListOf<MusicTrack>()
            val collections = mutableListOf<MusicCollectionItem>()

            for (entry in contents) {
                val entryObj = entry as? JsonObject ?: continue
                val responsive = entryObj["musicResponsiveListItemRenderer"] as? JsonObject
                if (responsive != null) {
                    parseResponsiveListItemTrack(responsive)?.let { tracks.add(it) }
                        ?: parseResponsiveListItemCollection(responsive)?.let { collections.add(it) }
                    continue
                }
                val twoRow = entryObj["musicTwoRowItemRenderer"] as? JsonObject
                if (twoRow != null) {
                    parseTwoRowItem(twoRow)?.let { parsed ->
                        when (parsed) {
                            is ParsedTwoRow.Track -> tracks.add(parsed.track)
                            is ParsedTwoRow.Collection -> collections.add(parsed.collection)
                        }
                    }
                }
            }

            if (tracks.isEmpty() && collections.isEmpty()) continue

            val lowerTitle = title.lowercase(Locale.ROOT)
            val layout = when {
                tracks.isNotEmpty() && collections.isEmpty() &&
                    (lowerTitle.contains("quick picks") || lowerTitle.contains("start radio") || container.containsKey("numItemsPerColumn")) ->
                    MusicShelfLayout.QUICK_PICKS_GRID
                tracks.isNotEmpty() && collections.isEmpty() && lowerTitle.contains("listen again") ->
                    MusicShelfLayout.LISTEN_AGAIN_GRID
                tracks.size >= collections.size -> MusicShelfLayout.TRACK_CAROUSEL
                else -> MusicShelfLayout.COLLECTION_CAROUSEL
            }

            shelves.add(
                MusicShelf(
                    id = "ytm_${index}_${lowerTitle.replace(Regex("[^a-z0-9]+"), "_")}",
                    title = title,
                    subtitle = subtitle,
                    layout = layout,
                    tracks = tracks.distinctBy { it.videoId },
                    collections = collections.distinctBy { it.id }
                )
            )
        }
        return shelves
    }

    internal fun parseSearchResult(jsonBody: String): MusicSearchResult {
        val root = parseRootObject(jsonBody) ?: return MusicSearchResult()
        var topTrack: MusicTrack? = null
        var topCollection: MusicCollectionItem? = null
        val tracks = mutableListOf<MusicTrack>()
        val collections = mutableListOf<MusicCollectionItem>()

        // Top Result card (`musicCardShelfRenderer`)
        val cardShelf = collectAllObjects(root, setOf("musicCardShelfRenderer")).firstOrNull()
        if (cardShelf != null) {
            val titleRuns = cardShelf["title"] as? JsonObject
            val titleText = extractRunsText(titleRuns).orEmpty()
            val subtitleText = extractRunsText(cardShelf["subtitle"] as? JsonObject).orEmpty()
            val thumb = extractBestThumbnail(cardShelf)
            val navEndpoint = findFirstObject(titleRuns ?: cardShelf, "navigationEndpoint")
                ?: cardShelf["onTap"] as? JsonObject
            val watchVideoId = navEndpoint?.obj("watchEndpoint")?.str("videoId")
            val browseEndpoint = navEndpoint?.obj("browseEndpoint")
            val browseId = browseEndpoint?.str("browseId")

            if (!watchVideoId.isNullOrBlank() && titleText.isNotBlank()) {
                val artistInfo = extractArtistAndDuration(cardShelf["subtitle"] as? JsonObject)
                topTrack = MusicTrack(
                    videoId = watchVideoId,
                    title = titleText,
                    artist = artistInfo.artist.ifBlank { subtitleText.substringBefore(" • ").ifBlank { "Unknown Artist" } },
                    artistId = artistInfo.artistId,
                    thumbnailUrl = thumb.ifBlank { fallbackTrackThumb(watchVideoId) },
                    durationMs = artistInfo.durationMs
                )
            } else if (!browseId.isNullOrBlank() && titleText.isNotBlank()) {
                topCollection = MusicCollectionItem(
                    id = browseId,
                    title = titleText,
                    subtitle = subtitleText,
                    thumbnailUrl = thumb,
                    type = inferCollectionType(browseId, subtitleText)
                )
            }

            // Secondary items embedded inside top card shelf
            val cardContents = cardShelf["contents"] as? JsonArray
            cardContents?.forEach { elem ->
                val item = (elem as? JsonObject)?.get("musicResponsiveListItemRenderer") as? JsonObject ?: return@forEach
                parseResponsiveListItemTrack(item)?.let { tracks.add(it) }
                    ?: parseResponsiveListItemCollection(item)?.let { collections.add(it) }
            }
        }

        val shelfObjects = collectAllObjects(root, setOf("musicShelfRenderer"))
        for (shelf in shelfObjects) {
            val contents = shelf["contents"] as? JsonArray ?: continue
            for (elem in contents) {
                val item = (elem as? JsonObject)?.get("musicResponsiveListItemRenderer") as? JsonObject ?: continue
                parseResponsiveListItemTrack(item)?.let { tracks.add(it) }
                    ?: parseResponsiveListItemCollection(item)?.let { collections.add(it) }
            }
        }

        return MusicSearchResult(
            topResultTrack = topTrack,
            topResultCollection = topCollection,
            tracks = tracks.distinctBy { it.videoId },
            collections = collections.distinctBy { it.id }
        )
    }

    internal fun parseSearchSuggestions(jsonBody: String): List<String> {
        val root = parseRootObject(jsonBody) ?: return emptyList()
        val suggestions = LinkedHashSet<String>()
        val renderers = collectAllObjects(root, setOf("searchSuggestionRenderer"))
        for (renderer in renderers) {
            val text = extractRunsText(renderer["suggestion"] as? JsonObject)?.trim()
                ?: renderer.obj("navigationEndpoint")?.obj("searchEndpoint")?.str("query")?.trim()
            if (!text.isNullOrBlank()) {
                suggestions.add(text)
            }
        }
        return suggestions.toList()
    }

    internal fun parseNextResult(jsonBody: String): MusicNextResult {
        val root = parseRootObject(jsonBody) ?: return MusicNextResult()
        val radioTracks = mutableListOf<MusicTrack>()

        val panelVideos = collectAllObjects(root, setOf("playlistPanelVideoRenderer"))
        for (videoObj in panelVideos) {
            val videoId = videoObj.str("videoId") ?: continue
            val title = extractRunsText(videoObj["title"] as? JsonObject)?.takeIf { it.isNotBlank() } ?: continue
            val byline = extractArtistAndDuration(videoObj["longBylineText"] as? JsonObject ?: videoObj["shortBylineText"] as? JsonObject)
            val durationText = extractRunsText(videoObj["lengthText"] as? JsonObject)
            val durationMs = parseDurationMs(durationText).takeIf { it > 0L } ?: byline.durationMs
            val thumb = extractBestThumbnail(videoObj).ifBlank { fallbackTrackThumb(videoId) }

            radioTracks.add(
                MusicTrack(
                    videoId = videoId,
                    title = title,
                    artist = byline.artist.ifBlank { "Unknown Artist" },
                    artistId = byline.artistId,
                    album = byline.album,
                    albumId = byline.albumId,
                    thumbnailUrl = thumb,
                    durationMs = durationMs
                )
            )
        }

        var lyricsBrowseId: String? = null
        var relatedBrowseId: String? = null

        val tabRenderers = collectAllObjects(root, setOf("tabRenderer"))
        for (tab in tabRenderers) {
            val tabTitle = tab.str("title")?.lowercase(Locale.ROOT).orEmpty()
            val browseId = tab.obj("endpoint")?.obj("browseEndpoint")?.str("browseId") ?: continue
            when {
                browseId.startsWith("MPLYt") || tabTitle.contains("lyric") -> lyricsBrowseId = browseId
                browseId.startsWith("MPTRt") || tabTitle.contains("related") -> relatedBrowseId = browseId
            }
        }

        return MusicNextResult(
            radioTracks = radioTracks.distinctBy { it.videoId },
            lyricsBrowseId = lyricsBrowseId,
            relatedBrowseId = relatedBrowseId
        )
    }

    internal fun parseLyrics(jsonBody: String): MusicLyrics? {
        val root = parseRootObject(jsonBody) ?: return null
        val descShelf = collectAllObjects(root, setOf("musicDescriptionShelfRenderer")).firstOrNull() ?: return null
        val text = extractRunsText(descShelf["description"] as? JsonObject)?.trim()
        if (text.isNullOrBlank()) return null
        val footer = extractRunsText(descShelf["footer"] as? JsonObject)?.trim()
        return MusicLyrics(text = text, source = footer)
    }

    internal fun parseCollectionDetail(
        jsonBody: String,
        browseId: String,
        fallbackTitle: String,
        fallbackType: MusicCollectionType
    ): MusicCollectionDetail? {
        val root = parseRootObject(jsonBody) ?: return null

        val header = collectAllObjects(
            root,
            setOf(
                "musicResponsiveHeaderRenderer",
                "musicDetailHeaderRenderer",
                "musicImmersiveHeaderRenderer",
                "musicVisualHeaderRenderer"
            )
        ).firstOrNull()

        val title = extractRunsText(header?.get("title") as? JsonObject)?.takeIf { it.isNotBlank() }
            ?: fallbackTitle.ifBlank { "Music Collection" }
        val subtitle = extractRunsText(header?.get("subtitle") as? JsonObject)
            ?: extractRunsText(header?.get("secondSubtitle") as? JsonObject)
            ?: ""
        val description = extractRunsText(header?.get("description") as? JsonObject)
            ?: header?.obj("description")?.obj("musicDescriptionShelfRenderer")?.let {
                extractRunsText(it["description"] as? JsonObject)
            }
        val headerThumb = header?.let { extractBestThumbnail(it) }.orEmpty()

        val tracks = mutableListOf<MusicTrack>()
        val relatedCollections = mutableListOf<MusicCollectionItem>()

        val listItems = collectAllObjects(root, setOf("musicResponsiveListItemRenderer"))
        for (item in listItems) {
            parseResponsiveListItemTrack(
                item = item,
                fallbackAlbum = if (fallbackType == MusicCollectionType.ALBUM || fallbackType == MusicCollectionType.SINGLE) title else null,
                fallbackAlbumId = if (fallbackType == MusicCollectionType.ALBUM || fallbackType == MusicCollectionType.SINGLE) browseId else null,
                fallbackArtist = if (fallbackType == MusicCollectionType.ARTIST) title else subtitle.substringAfter("• ", "").substringBefore(" •").takeIf { it.isNotBlank() },
                fallbackThumb = headerThumb
            )?.let { tracks.add(it) }
        }

        val twoRowItems = collectAllObjects(root, setOf("musicTwoRowItemRenderer"))
        for (item in twoRowItems) {
            when (val parsed = parseTwoRowItem(item)) {
                is ParsedTwoRow.Collection -> {
                    if (parsed.collection.id != browseId) {
                        relatedCollections.add(parsed.collection)
                    }
                }
                is ParsedTwoRow.Track -> {
                    if (tracks.size < 50) {
                        tracks.add(parsed.track)
                    }
                }
                null -> Unit
            }
        }

        val resolvedThumb = headerThumb.ifBlank { tracks.firstOrNull()?.thumbnailUrl.orEmpty() }
        return MusicCollectionDetail(
            id = browseId,
            title = title,
            subtitle = subtitle,
            description = description,
            thumbnailUrl = resolvedThumb,
            type = inferCollectionType(browseId, subtitle, fallbackType),
            tracks = tracks.distinctBy { it.videoId },
            relatedCollections = relatedCollections.distinctBy { it.id }.take(15)
        )
    }

    // --- Item Parsers ---

    private sealed class ParsedTwoRow {
        data class Track(val track: MusicTrack) : ParsedTwoRow()
        data class Collection(val collection: MusicCollectionItem) : ParsedTwoRow()
    }

    private fun parseTwoRowItem(item: JsonObject): ParsedTwoRow? {
        val title = extractRunsText(item["title"] as? JsonObject)?.takeIf { it.isNotBlank() } ?: return null
        val subtitleObj = item["subtitle"] as? JsonObject
        val subtitle = extractRunsText(subtitleObj).orEmpty()
        val thumb = extractBestThumbnail(item)

        val navEndpoint = item["navigationEndpoint"] as? JsonObject
        val watchVideoId = navEndpoint?.obj("watchEndpoint")?.str("videoId")
        if (!watchVideoId.isNullOrBlank()) {
            val info = extractArtistAndDuration(subtitleObj)
            return ParsedTwoRow.Track(
                MusicTrack(
                    videoId = watchVideoId,
                    title = title,
                    artist = info.artist.ifBlank { subtitle.substringBefore(" • ").ifBlank { "Unknown Artist" } },
                    artistId = info.artistId,
                    album = info.album,
                    albumId = info.albumId,
                    thumbnailUrl = thumb.ifBlank { fallbackTrackThumb(watchVideoId) },
                    durationMs = info.durationMs,
                    isExplicit = hasExplicitBadge(item)
                )
            )
        }

        val browseId = navEndpoint?.obj("browseEndpoint")?.str("browseId")
            ?: item.obj("thumbnailOverlay")?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")?.obj("watchPlaylistEndpoint")?.str("playlistId")
            ?: return null

        return ParsedTwoRow.Collection(
            MusicCollectionItem(
                id = browseId,
                title = title,
                subtitle = subtitle,
                thumbnailUrl = thumb,
                type = inferCollectionType(browseId, subtitle)
            )
        )
    }

    private fun parseResponsiveListItemTrack(
        item: JsonObject,
        fallbackAlbum: String? = null,
        fallbackAlbumId: String? = null,
        fallbackArtist: String? = null,
        fallbackThumb: String = ""
    ): MusicTrack? {
        val videoId = extractVideoIdFromResponsiveItem(item) ?: return null
        val flexColumns = item["flexColumns"] as? JsonArray ?: return null
        val firstColText = extractFlexColumnTextObj(flexColumns.getOrNull(0))
        val secondColText = extractFlexColumnTextObj(flexColumns.getOrNull(1))
        val thirdColText = extractFlexColumnTextObj(flexColumns.getOrNull(2))

        val title = extractRunsText(firstColText)?.takeIf { it.isNotBlank() } ?: return null
        val secondInfo = extractArtistAndDuration(secondColText)
        val thirdInfo = extractArtistAndDuration(thirdColText)

        // Duration may also live in fixedColumns
        val fixedColumns = item["fixedColumns"] as? JsonArray
        val fixedDurationText = fixedColumns?.firstOrNull()
            ?.let { it as? JsonObject }
            ?.obj("musicResponsiveListItemFixedColumnRenderer")
            ?.let { extractRunsText(it["text"] as? JsonObject) }

        val durationMs = parseDurationMs(fixedDurationText).takeIf { it > 0L }
            ?: secondInfo.durationMs.takeIf { it > 0L }
            ?: thirdInfo.durationMs

        val artist = secondInfo.artist.ifBlank { fallbackArtist.orEmpty() }.ifBlank { "Unknown Artist" }
        val playCount = listOfNotNull(secondInfo.playCount, thirdInfo.playCount).firstOrNull()
        val thumb = extractBestThumbnail(item).ifBlank { fallbackThumb }.ifBlank { fallbackTrackThumb(videoId) }

        return MusicTrack(
            videoId = videoId,
            title = title,
            artist = artist,
            artistId = secondInfo.artistId,
            album = secondInfo.album ?: thirdInfo.album ?: fallbackAlbum,
            albumId = secondInfo.albumId ?: thirdInfo.albumId ?: fallbackAlbumId,
            thumbnailUrl = thumb,
            durationMs = durationMs,
            isExplicit = hasExplicitBadge(item),
            playCountText = playCount
        )
    }

    private fun parseResponsiveListItemCollection(item: JsonObject): MusicCollectionItem? {
        val browseId = item.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId") ?: return null
        val flexColumns = item["flexColumns"] as? JsonArray ?: return null
        val title = extractRunsText(extractFlexColumnTextObj(flexColumns.getOrNull(0)))?.takeIf { it.isNotBlank() }
            ?: return null
        val subtitle = extractRunsText(extractFlexColumnTextObj(flexColumns.getOrNull(1))).orEmpty()
        val thumb = extractBestThumbnail(item)

        return MusicCollectionItem(
            id = browseId,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = thumb,
            type = inferCollectionType(browseId, subtitle)
        )
    }

    private fun extractVideoIdFromResponsiveItem(item: JsonObject): String? {
        item.obj("playlistItemData")?.str("videoId")?.takeIf { it.isNotBlank() }?.let { return it }
        item.obj("overlay")?.obj("musicItemThumbnailOverlayRenderer")
            ?.obj("content")?.obj("musicPlayButtonRenderer")
            ?.obj("playNavigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
            ?.takeIf { it.isNotBlank() }?.let { return it }
        val flexColumns = item["flexColumns"] as? JsonArray
        val firstCol = extractFlexColumnTextObj(flexColumns?.getOrNull(0))
        val runs = firstCol?.get("runs") as? JsonArray
        runs?.forEach { run ->
            val vid = (run as? JsonObject)?.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
            if (!vid.isNullOrBlank()) return vid
        }
        return null
    }

    private fun extractFlexColumnTextObj(element: JsonElement?): JsonObject? {
        return (element as? JsonObject)
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")
    }

    private data class ParsedByline(
        val artist: String = "",
        val artistId: String? = null,
        val album: String? = null,
        val albumId: String? = null,
        val durationMs: Long = 0L,
        val playCount: String? = null
    )

    private fun extractArtistAndDuration(textObj: JsonObject?): ParsedByline {
        val runs = textObj?.get("runs") as? JsonArray ?: return ParsedByline()
        val artists = mutableListOf<String>()
        var artistId: String? = null
        var album: String? = null
        var albumId: String? = null
        var durationMs = 0L
        var playCount: String? = null
        val fallbackTokens = mutableListOf<String>()

        for (run in runs) {
            val runObj = run as? JsonObject ?: continue
            val text = runObj.str("text")?.trim().orEmpty()
            if (text.isEmpty() || text == "•" || text == "," || text == "&" || text == "·") continue

            val browseEndpoint = runObj.obj("navigationEndpoint")?.obj("browseEndpoint")
            val browseId = browseEndpoint?.str("browseId")
            val pageType = browseEndpoint?.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")
                ?.str("pageType")

            when {
                pageType == "MUSIC_PAGE_TYPE_ARTIST" || (browseId?.startsWith("UC") == true) -> {
                    artists.add(text)
                    if (artistId == null) artistId = browseId
                }
                pageType == "MUSIC_PAGE_TYPE_ALBUM" || (browseId?.startsWith("MPREb_") == true) -> {
                    if (album == null) {
                        album = text
                        albumId = browseId
                    }
                }
                isDurationToken(text) -> {
                    durationMs = parseDurationMs(text)
                }
                text.contains("play", ignoreCase = true) || text.contains("view", ignoreCase = true) -> {
                    playCount = text
                }
                !isMediaTypeBadge(text) -> {
                    fallbackTokens.add(text)
                }
            }
        }

        val resolvedArtist = when {
            artists.isNotEmpty() -> artists.joinToString(", ")
            fallbackTokens.isNotEmpty() -> fallbackTokens.first()
            else -> ""
        }
        return ParsedByline(
            artist = resolvedArtist,
            artistId = artistId,
            album = album,
            albumId = albumId,
            durationMs = durationMs,
            playCount = playCount
        )
    }

    private fun isMediaTypeBadge(text: String): Boolean {
        return when (text.lowercase(Locale.ROOT)) {
            "song", "video", "album", "single", "ep", "playlist", "artist", "podcast", "episode" -> true
            else -> false
        }
    }

    private fun isDurationToken(text: String): Boolean {
        return DURATION_REGEX.matches(text)
    }

    internal fun parseDurationMs(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun hasExplicitBadge(item: JsonObject): Boolean {
        val badges = item["badges"] as? JsonArray ?: item["subtitleBadges"] as? JsonArray ?: return false
        return badges.any { badge ->
            val iconType = (badge as? JsonObject)
                ?.obj("musicInlineBadgeRenderer")
                ?.obj("icon")
                ?.str("iconType")
            iconType.equals("MUSIC_EXPLICIT_BADGE", ignoreCase = true)
        }
    }

    private fun inferCollectionType(
        browseId: String,
        subtitle: String,
        fallback: MusicCollectionType = MusicCollectionType.PLAYLIST
    ): MusicCollectionType {
        val lowerSub = subtitle.lowercase(Locale.ROOT)
        return when {
            browseId.startsWith("UC") || lowerSub.startsWith("artist") -> MusicCollectionType.ARTIST
            browseId.startsWith("MPREb_") -> {
                if (lowerSub.startsWith("single") || lowerSub.startsWith("ep")) MusicCollectionType.SINGLE
                else MusicCollectionType.ALBUM
            }
            browseId.startsWith("RD") || lowerSub.contains("mix") -> MusicCollectionType.MIX
            browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("OLAK") -> MusicCollectionType.PLAYLIST
            lowerSub.startsWith("album") -> MusicCollectionType.ALBUM
            lowerSub.startsWith("single") -> MusicCollectionType.SINGLE
            else -> fallback
        }
    }

    private fun normalizeBrowseId(rawId: String, type: MusicCollectionType): String {
        return if (
            (type == MusicCollectionType.PLAYLIST || rawId.startsWith("PL") || rawId.startsWith("OLAK") || rawId.startsWith("RDCLAK")) &&
            !rawId.startsWith("VL") &&
            !rawId.startsWith("MPREb_") &&
            !rawId.startsWith("UC")
        ) {
            "VL$rawId"
        } else {
            rawId
        }
    }

    private fun extractShelfTitle(shelf: JsonObject): String? {
        val header = shelf.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")
            ?: shelf.obj("header")?.obj("musicShelfBasicHeaderRenderer")
        return extractRunsText(header?.get("title") as? JsonObject)
            ?: extractRunsText(shelf["title"] as? JsonObject)
    }

    private fun extractShelfSubtitle(shelf: JsonObject): String? {
        val header = shelf.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")
        return extractRunsText(header?.get("strapline") as? JsonObject)
    }

    private fun extractBestThumbnail(obj: JsonObject): String {
        val thumbArrays = collectAllArrays(obj, "thumbnails")
        var bestUrl = ""
        var bestWidth = -1
        for (arr in thumbArrays) {
            for (entry in arr) {
                val t = entry as? JsonObject ?: continue
                val url = t.str("url") ?: continue
                val width = (t["width"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
                if (width >= bestWidth) {
                    bestWidth = width
                    bestUrl = url
                }
            }
            if (bestUrl.isNotBlank()) break
        }
        return if (bestUrl.startsWith("//")) "https:$bestUrl" else bestUrl
    }

    private fun fallbackTrackThumb(videoId: String): String =
        "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    // --- HTTP & JSON Traversal Utilities ---

    private fun buildBrowsePayload(browseId: String, params: String?, countryCode: String): String {
        return buildJsonObject {
            put("browseId", browseId)
            if (!params.isNullOrBlank()) put("params", params)
            putClientContext(countryCode)
        }.toString()
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putClientContext(countryCode: String) {
        val lang = Locale.getDefault().language.ifBlank { "en" }
        putJsonObject("context") {
            putJsonObject("client") {
                put("clientName", CLIENT_NAME)
                put("clientVersion", CLIENT_VERSION)
                put("hl", lang)
                put("gl", countryCode.uppercase(Locale.ROOT).ifBlank { "US" })
            }
        }
    }

    private fun post(endpoint: String, payload: String): String? {
        val request = Request.Builder()
            .url("$BASE_URL/$endpoint?prettyPrint=false")
            .header("User-Agent", Constants.DESKTOP_USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-YouTube-Client-Name", CLIENT_NAME_ID)
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    PTLog.w(TAG, "YTMusic $endpoint HTTP ${response.code}")
                    return null
                }
                response.body.string()
            }
        }.onFailure { e ->
            PTLog.w(TAG, "YTMusic $endpoint failed: ${e.message}")
        }.getOrNull()
    }

    private fun parseRootObject(jsonBody: String): JsonObject? {
        if (jsonBody.isBlank()) return null
        return runCatching { json.parseToJsonElement(jsonBody).jsonObject }.getOrNull()
    }

    private fun extractRunsText(obj: JsonObject?): String? {
        if (obj == null) return null
        obj.str("simpleText")?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return null
        val text = buildString {
            for (run in runs) {
                (run as? JsonObject)?.str("text")?.let { append(it) }
            }
        }.trim()
        return text.takeIf { it.isNotEmpty() }
    }

    private fun collectAllObjects(root: JsonElement, targetKeys: Set<String>): List<JsonObject> {
        val results = mutableListOf<JsonObject>()
        fun walk(el: JsonElement) {
            when (el) {
                is JsonObject -> {
                    for ((key, value) in el) {
                        if (key in targetKeys && value is JsonObject) {
                            results.add(value)
                        }
                        walk(value)
                    }
                }
                is JsonArray -> el.forEach { walk(it) }
                else -> Unit
            }
        }
        walk(root)
        return results
    }

    private fun findFirstObject(root: JsonElement, targetKey: String): JsonObject? {
        return collectAllObjects(root, setOf(targetKey)).firstOrNull()
    }

    private fun collectAllArrays(root: JsonElement, targetKey: String): List<JsonArray> {
        val results = mutableListOf<JsonArray>()
        fun walk(el: JsonElement) {
            when (el) {
                is JsonObject -> {
                    for ((key, value) in el) {
                        if (key == targetKey && value is JsonArray) {
                            results.add(value)
                        } else {
                            walk(value)
                        }
                    }
                }
                is JsonArray -> el.forEach { walk(it) }
                else -> Unit
            }
        }
        walk(root)
        return results
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.intOrParsed(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
    private fun JsonObject.longOrParsed(key: String): Long? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

    /**
     * Pre-warms TCP + TLS 1.3 connection pool to `music.youtube.com` and `www.youtube.com`
     * when the user enters PlayTube Music so the first song tap pays zero handshake latency.
     */
    fun prewarmConnections() {
        val targets = listOf(
            "https://www.youtube.com/generate_204",
            "https://music.youtube.com/generate_204"
        )
        for (url in targets) {
            val req = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", VR_USER_AGENT)
                .build()
            runCatching {
                httpClient.newCall(req).enqueue(object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = Unit
                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        response.close()
                    }
                })
            }
        }
    }

    private fun defaultCountry(): String = Locale.getDefault().country.ifBlank { "US" }

    companion object {
        private const val TAG = "YouTubeMusicClient"
        private const val BASE_URL = "https://music.youtube.com/youtubei/v1"
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_NAME_ID = "67"
        private const val CLIENT_VERSION = "1.20260301.01.00"
        private const val VR_CLIENT_NAME = "ANDROID_VR"
        private const val VR_CLIENT_NAME_ID = "28"
        private const val VR_CLIENT_VERSION = "1.60.19"
        private const val VR_USER_AGENT = Constants.ANDROID_VR_USER_AGENT
        private const val IOS_PRODUCER_CLIENT_NAME = "IOS_PRODUCER"
        private const val IOS_PRODUCER_CLIENT_NAME_ID = "92"
        private const val IOS_PRODUCER_CLIENT_VERSION = "0.147.945"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val DURATION_REGEX = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")
    }
}
