/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import com.arslandaim.playtube.utils.VideoUtils
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

data class ParsedSubscription(
    val channelId: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val subscriberCount: Long? = null
)

/**
 * Streaming RFC-4180 CSV parser for YouTube Takeout `subscriptions.csv` files.
 *
 * Expected Takeout columns: `Channel Id,Channel Url,Channel Title`
 * - Strips UTF-8 BOM if present
 * - Preserves commas and escaped quotes inside quoted channel titles
 * - Auto-detects and skips header rows (including localized Takeout headers)
 * - Deduplicates channels by `channelId` while preserving file order
 */
object SubscriptionCsvParser {

    fun parse(inputStream: InputStream): List<ParsedSubscription> {
        return parse(BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)))
    }

    fun parse(reader: BufferedReader): List<ParsedSubscription> {
        val byChannelId = LinkedHashMap<String, ParsedSubscription>()
        var isFirstLine = true

        reader.forEachLine { rawLine ->
            val line = if (isFirstLine) {
                isFirstLine = false
                rawLine.removePrefix("\uFEFF")
            } else {
                rawLine
            }

            if (line.isBlank()) return@forEachLine

            val columns = parseCsvLine(line)
            if (columns.isEmpty()) return@forEachLine

            val col0 = columns.getOrNull(0)?.trim().orEmpty()
            val col1 = columns.getOrNull(1)?.trim().orEmpty()
            val col2 = columns.getOrNull(2)?.trim().orEmpty()

            val channelId = resolveChannelId(col0, col1) ?: return@forEachLine
            val title = col2.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }.orEmpty()

            val existing = byChannelId[channelId]
            if (existing == null || (existing.title.isBlank() && title.isNotBlank())) {
                byChannelId[channelId] = ParsedSubscription(channelId = channelId, title = title)
            }
        }

        return byChannelId.values.toList()
    }

    internal fun parseCsvLine(line: String): List<String> {
        val fields = ArrayList<String>(3)
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = line.length

        while (i < len) {
            val c = line[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && line[i + 1] == '"') {
                        current.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    current.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        fields.add(current.toString())
                        current.setLength(0)
                    }
                    else -> current.append(c)
                }
            }
            i++
        }
        fields.add(current.toString())
        return fields
    }

    private fun resolveChannelId(col0: String, col1: String): String? {
        if (isValidChannelId(col0)) return col0
        VideoUtils.extractChannelId(col0)?.let { return it }
        if (isValidChannelId(col1)) return col1
        VideoUtils.extractChannelId(col1)?.let { return it }
        return null
    }

    private fun isValidChannelId(candidate: String): Boolean {
        return candidate.startsWith("UC") && candidate.length >= 20 && !candidate.contains(' ') && !candidate.contains('/')
    }
}
