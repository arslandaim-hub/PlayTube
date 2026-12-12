/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import android.net.Uri
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class DashManifestPlan(
    val mpdXml: String,
    val videoStreams: List<StreamItem>,
    val audioStream: StreamItem?,
    val durationMs: Long
) {
    val includesAudio: Boolean get() = audioStream != null
}

@UnstableApi
data class BuiltDashManifest(
    val manifest: DashManifest,
    val videoStreams: List<StreamItem>,
    val audioStream: StreamItem?,
    val durationMs: Long
) {
    val includesAudio: Boolean get() = audioStream != null
}

@Singleton
class AdaptiveDashManifestGenerator @Inject constructor() {

    companion object {
        private const val TAG = "AdaptiveDashManifestGenerator"
        private const val MIN_DISTINCT_VIDEO_TIERS = 2
    }

    /**
     * Returns true when the bundle contains a valid duration and at least two uniform-container
     * adaptive video representations with valid DASH init/index byte ranges.
     */
    fun canGenerateDashManifest(bundle: StreamBundle): Boolean {
        if (bundle.isLive || bundle.isUpcoming) return false
        if (bundle.durationMs <= 0L) return false
        return selectDashVideoStreams(bundle).size >= MIN_DISTINCT_VIDEO_TIERS
    }

    /**
     * Selects the richest single uniform container + codec-family set of adaptive video streams
     * so Media3's AdaptiveTrackSelection can switch seamlessly across every resolution in a
     * single AdaptationSet without decoder/container mismatches.
     */
    fun selectDashVideoStreams(bundle: StreamBundle): List<StreamItem> {
        val rawCandidates = bundle.dashVideoStreams
            .ifEmpty { bundle.videoStreams }
            .filter { it.isAdaptive && it.hasDashByteRanges }
        if (rawCandidates.isEmpty()) return emptyList()

        data class CodecGroupKey(val mimeType: String, val codecFamily: String)

        val grouped = rawCandidates.groupBy { stream ->
            val mime = normalizeVideoMime(stream)
            val family = normalizeVideoCodecFamily(stream, mime)
            CodecGroupKey(mime, family)
        }

        val deduplicatedGroups = grouped.mapNotNull { (key, streams) ->
            // Keep one best stream per (height, fpsTier) so the AdaptationSet has a clean ABR ladder.
            val perTier = streams
                .groupBy { stream ->
                    val h = resolveHeight(stream)
                    val fpsTier = if (resolveFps(stream) >= 48) 60 else 30
                    h to fpsTier
                }
                .filterKeys { (h, _) -> h > 0 }
                .values
                .mapNotNull { tierStreams ->
                    tierStreams.maxByOrNull { it.bitrate }
                }
                .sortedWith(
                    compareBy<StreamItem> { resolveHeight(it) }
                        .thenBy { resolveFps(it) }
                        .thenBy { it.bitrate }
                )

            val distinctHeights = perTier.map { resolveHeight(it) }.distinct().size
            if (distinctHeights >= MIN_DISTINCT_VIDEO_TIERS) {
                key to perTier
            } else {
                null
            }
        }

        if (deduplicatedGroups.isEmpty()) return emptyList()

        // Prefer universally hardware-accelerated codec families (vp9 / avc1) over av01.
        // Among them, pick the group covering the most Auto-eligible tiers (<= 1080p),
        // then total distinct tiers, breaking ties in favor of WebM/VP9 (optimal with SABR).
        val nonAv1Groups = deduplicatedGroups.filter { it.first.codecFamily != "av01" }
        val pool = nonAv1Groups.ifEmpty { deduplicatedGroups }

        return pool.maxWithOrNull(
            compareBy<Pair<CodecGroupKey, List<StreamItem>>> { (_, streams) ->
                streams.map { resolveHeight(it) }.distinct().count { it <= 1080 }
            }.thenBy { (_, streams) ->
                streams.map { resolveHeight(it) }.distinct().size
            }.thenBy { (key, _) ->
                when (key.codecFamily) {
                    "vp9" -> 3
                    "avc1" -> 2
                    else -> 1
                }
            }.thenBy { (_, streams) ->
                streams.maxOfOrNull { resolveHeight(it) } ?: 0
            }
        )?.second ?: emptyList()
    }

    /**
     * Selects the matching adaptive audio stream with valid DASH byte ranges, if available.
     */
    fun selectDashAudioStream(
        bundle: StreamBundle,
        preferredAudioUrl: String? = null
    ): StreamItem? {
        val rangedAudio = bundle.audioStreams.filter { it.hasDashByteRanges }
        if (rangedAudio.isEmpty()) return null

        val targetUrl = preferredAudioUrl?.takeIf { it.isNotBlank() }
            ?: bundle.bestAudioStreamUrl?.takeIf { it.isNotBlank() }

        if (targetUrl != null) {
            rangedAudio.firstOrNull { it.url == targetUrl }?.let { return it }
            // When caller explicitly requested a custom audio URL that lacks byte ranges,
            // return null so PlaybackManager can merge that exact URL externally instead of substituting.
            if (!preferredAudioUrl.isNullOrBlank()) return null
        }

        return rangedAudio.firstOrNull()
    }

    /**
     * Generates a validated [DashManifestPlan] containing standards-compliant MPEG-DASH MPD XML
     * with `<SegmentBase indexRange>` and `<Initialization range>` elements.
     * Returns null if the bundle does not meet the requirements for seamless DASH ABR.
     */
    fun buildManifestPlan(
        bundle: StreamBundle,
        preferredAudioUrl: String? = null,
        durationMsOverride: Long = 0L
    ): DashManifestPlan? {
        if (bundle.isLive || bundle.isUpcoming) return null
        val durationMs = if (durationMsOverride > 0L) durationMsOverride else bundle.durationMs
        if (durationMs <= 0L) return null

        val videoStreams = selectDashVideoStreams(bundle)
        if (videoStreams.size < MIN_DISTINCT_VIDEO_TIERS) return null

        val audioStream = selectDashAudioStream(bundle, preferredAudioUrl)
        val xml = generateMpdXml(videoStreams, audioStream, durationMs)
        return DashManifestPlan(
            mpdXml = xml,
            videoStreams = videoStreams,
            audioStream = audioStream,
            durationMs = durationMs
        )
    }

    /**
     * Parses the generated MPD XML directly into a Media3 [DashManifest] in memory
     * (no network request or Base64 encoding overhead).
     */
    @OptIn(UnstableApi::class)
    fun buildDashManifest(
        bundle: StreamBundle,
        preferredAudioUrl: String? = null,
        durationMsOverride: Long = 0L,
        baseUri: Uri? = null
    ): BuiltDashManifest? {
        val plan = buildManifestPlan(bundle, preferredAudioUrl, durationMsOverride) ?: return null
        return try {
            val parser = DashManifestParser()
            val resolvedBaseUri = baseUri ?: Uri.EMPTY
            val manifest = ByteArrayInputStream(plan.mpdXml.toByteArray(Charsets.UTF_8)).use { input ->
                parser.parse(resolvedBaseUri, input)
            }
            PTLog.d(
                TAG,
                "Built in-memory DashManifest (${plan.videoStreams.size} video tiers, includesAudio=${plan.includesAudio}, durationMs=${plan.durationMs})"
            )
            BuiltDashManifest(
                manifest = manifest,
                videoStreams = plan.videoStreams,
                audioStream = plan.audioStream,
                durationMs = plan.durationMs
            )
        } catch (e: Exception) {
            PTLog.w(TAG, "Failed to parse synthetic DashManifest, falling back to single-stream source: ${e.message}")
            null
        }
    }

    /**
     * Generates a standards-compliant MPEG-DASH `isoff-on-demand` MPD XML string with exact
     * byte-range `<SegmentBase>` and `<Initialization>` blocks for each representation.
     */
    fun generateMpdXml(
        videoStreams: List<StreamItem>,
        audioStream: StreamItem?,
        durationMs: Long
    ): String {
        val durationAttr = formatIsoDuration(durationMs)
        val xmlBuilder = StringBuilder(2048)

        xmlBuilder.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        xmlBuilder.append(
            """<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" profiles="urn:mpeg:dash:profile:isoff-on-demand:2011" type="static" minBufferTime="PT1.5S" mediaPresentationDuration="$durationAttr">"""
        ).append('\n')
        xmlBuilder.append("""  <Period id="0" start="PT0S">""").append('\n')

        // 1. Video AdaptationSet (all representations share the same container MIME & codec family)
        if (videoStreams.isNotEmpty()) {
            val videoMime = normalizeVideoMime(videoStreams.first())
            xmlBuilder.append(
                """    <AdaptationSet id="0" mimeType="$videoMime" contentType="video" subsegmentAlignment="true" subsegmentStartsWithSAP="1">"""
            ).append('\n')

            for ((index, stream) in videoStreams.withIndex()) {
                val height = resolveHeight(stream)
                val width = if (stream.width > 0) stream.width else estimateWidthForHeight(height)
                val fps = resolveFps(stream)
                val bandwidth = if (stream.bitrate > 0) stream.bitrate else estimateVideoBitrate(height, fps)
                val codec = resolveVideoCodec(stream, videoMime)
                val repId = if (stream.itag > 0) "v_${stream.itag}_$index" else "v_$index"
                val escapedUrl = escapeXml(stream.url)
                val fpsAttr = if (fps > 0) """ frameRate="$fps"""" else ""

                xmlBuilder.append(
                    """      <Representation id="$repId" bandwidth="$bandwidth" width="$width" height="$height"$fpsAttr codecs="${escapeXml(codec)}">"""
                ).append('\n')
                xmlBuilder.append("""        <BaseURL>$escapedUrl</BaseURL>""").append('\n')
                xmlBuilder.append(
                    """        <SegmentBase indexRange="${stream.indexStart}-${stream.indexEnd}">"""
                ).append('\n')
                xmlBuilder.append(
                    """          <Initialization range="${stream.initStart}-${stream.initEnd}"/>"""
                ).append('\n')
                xmlBuilder.append("""        </SegmentBase>""").append('\n')
                xmlBuilder.append("""      </Representation>""").append('\n')
            }
            xmlBuilder.append("""    </AdaptationSet>""").append('\n')
        }

        // 2. Audio AdaptationSet (included when preferred audio stream has valid byte ranges)
        if (audioStream != null && audioStream.hasDashByteRanges) {
            val audioMime = normalizeAudioMime(audioStream)
            val langAttr = audioStream.languageTag
                ?.takeIf { it.isNotBlank() }
                ?.let { """ lang="${escapeXml(it)}"""" }
                ?: ""
            val bandwidth = if (audioStream.bitrate > 0) {
                audioStream.bitrate
            } else {
                val kbps = audioStream.quality.filter { it.isDigit() }.toIntOrNull() ?: 128
                kbps * 1000
            }
            val codec = resolveAudioCodec(audioStream, audioMime)
            val repId = if (audioStream.itag > 0) "a_${audioStream.itag}" else "a_0"
            val escapedUrl = escapeXml(audioStream.url)

            xmlBuilder.append(
                """    <AdaptationSet id="1" mimeType="$audioMime" contentType="audio"$langAttr subsegmentAlignment="true">"""
            ).append('\n')
            xmlBuilder.append(
                """      <Representation id="$repId" bandwidth="$bandwidth" codecs="${escapeXml(codec)}">"""
            ).append('\n')
            xmlBuilder.append("""        <BaseURL>$escapedUrl</BaseURL>""").append('\n')
            xmlBuilder.append(
                """        <SegmentBase indexRange="${audioStream.indexStart}-${audioStream.indexEnd}">"""
            ).append('\n')
            xmlBuilder.append(
                """          <Initialization range="${audioStream.initStart}-${audioStream.initEnd}"/>"""
            ).append('\n')
            xmlBuilder.append("""        </SegmentBase>""").append('\n')
            xmlBuilder.append("""      </Representation>""").append('\n')
            xmlBuilder.append("""    </AdaptationSet>""").append('\n')
        }

        xmlBuilder.append("""  </Period>""").append('\n')
        xmlBuilder.append("""</MPD>""")
        return xmlBuilder.toString()
    }

    /**
     * Converts MPD XML into an in-memory Data URI string.
     */
    fun generateDataUri(bundle: StreamBundle, durationSeconds: Long = 0L): String? {
        val durationMs = if (durationSeconds > 0L) durationSeconds * 1000L else bundle.durationMs
        val plan = buildManifestPlan(bundle, durationMsOverride = durationMs) ?: return null
        val base64Xml = Base64.encodeToString(plan.mpdXml.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        PTLog.d(TAG, "Generated synthetic DASH MPD Data URI (xml length: ${plan.mpdXml.length})")
        return "data:application/dash+xml;base64,$base64Xml"
    }

    private fun formatIsoDuration(durationMs: Long): String {
        val safeMs = durationMs.coerceAtLeast(1_000L)
        return String.format(Locale.US, "PT%.3fS", safeMs / 1000.0)
    }

    private fun normalizeVideoMime(stream: StreamItem): String {
        val rawMime = stream.mimeType?.lowercase(Locale.ROOT).orEmpty()
        val format = stream.format.lowercase(Locale.ROOT)
        return when {
            rawMime.contains("webm") || format == "webm" -> "video/webm"
            else -> "video/mp4"
        }
    }

    private fun normalizeAudioMime(stream: StreamItem): String {
        val rawMime = stream.mimeType?.lowercase(Locale.ROOT).orEmpty()
        val format = stream.format.lowercase(Locale.ROOT)
        val codec = stream.codec?.lowercase(Locale.ROOT).orEmpty()
        return when {
            rawMime.contains("webm") || format == "webm" || format == "opus" || codec.contains("opus") -> "audio/webm"
            else -> "audio/mp4"
        }
    }

    private fun normalizeVideoCodecFamily(stream: StreamItem, mime: String): String {
        val codec = stream.codec?.lowercase(Locale.ROOT).orEmpty()
        return when {
            codec.startsWith("vp9") || codec.startsWith("vp09") -> "vp9"
            codec.startsWith("avc1") -> "avc1"
            codec.startsWith("av01") -> "av01"
            mime == "video/webm" -> "vp9"
            else -> "avc1"
        }
    }

    private fun resolveVideoCodec(stream: StreamItem, videoMime: String): String {
        val raw = stream.codec?.trim().orEmpty()
        if (raw.isNotEmpty()) return raw
        return if (videoMime == "video/webm") "vp9" else "avc1.640028"
    }

    private fun resolveAudioCodec(stream: StreamItem, audioMime: String): String {
        val raw = stream.codec?.trim().orEmpty()
        if (raw.isNotEmpty()) return raw
        return if (audioMime == "audio/webm") "opus" else "mp4a.40.2"
    }

    private fun resolveHeight(stream: StreamItem): Int {
        if (stream.height > 0) return stream.height
        return VideoUtils.parseResolutionHeight(stream.quality)
    }

    private fun resolveFps(stream: StreamItem): Int {
        if (stream.fps > 0) return stream.fps
        return if (VideoUtils.isHighFrameRate(stream.quality)) 60 else 30
    }

    private fun estimateWidthForHeight(height: Int): Int {
        return when {
            height >= 2160 -> 3840
            height >= 1440 -> 2560
            height >= 1080 -> 1920
            height >= 720 -> 1280
            height >= 480 -> 854
            height >= 360 -> 640
            height >= 240 -> 426
            else -> 256
        }
    }

    private fun estimateVideoBitrate(height: Int, fps: Int): Int {
        val base = when {
            height >= 2160 -> 15_000_000
            height >= 1440 -> 8_000_000
            height >= 1080 -> 4_000_000
            height >= 720 -> 2_000_000
            height >= 480 -> 1_000_000
            height >= 360 -> 500_000
            else -> 250_000
        }
        return if (fps >= 48) (base * 1.4).toInt() else base
    }

    private fun escapeXml(input: String): String {
        return input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
