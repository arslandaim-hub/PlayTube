/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class SubscriptionCsvParserTest {

    private fun parse(csv: String): List<ParsedSubscription> {
        return SubscriptionCsvParser.parse(ByteArrayInputStream(csv.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `parses standard YouTube Takeout CSV with UTF-8 BOM, commas, and escaped quotes`() {
        val csv = "\uFEFFChannel Id,Channel Url,Channel Title\n" +
            "UC_x5XG1OV2P6uZZ5FSM9Ttw,http://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,Google for Developers\n" +
            "UCBJycsmduvYEL83R_U4JriQ,http://www.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ,\"Marques, \"\"MKBHD\"\" Brownlee\"\n" +
            "\n" +
            "UCXuqSBlHAE6Xw-yeJA0Tunw,http://www.youtube.com/channel/UCXuqSBlHAE6Xw-yeJA0Tunw,\"Linus, Tech & Tips\"\n"

        val parsed = parse(csv)

        assertEquals(3, parsed.size)
        assertEquals(
            ParsedSubscription("UC_x5XG1OV2P6uZZ5FSM9Ttw", "Google for Developers"),
            parsed[0]
        )
        assertEquals(
            ParsedSubscription("UCBJycsmduvYEL83R_U4JriQ", "Marques, \"MKBHD\" Brownlee"),
            parsed[1]
        )
        assertEquals(
            ParsedSubscription("UCXuqSBlHAE6Xw-yeJA0Tunw", "Linus, Tech & Tips"),
            parsed[2]
        )
    }

    @Test
    fun `skips localized headers and parses headerless CSVs`() {
        val localized = """
            ID de chaîne,URL de chaîne,Titre de chaîne
            UC_x5XG1OV2P6uZZ5FSM9Ttw,https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,Chaîne Française
        """.trimIndent()

        val headerless = "UC_x5XG1OV2P6uZZ5FSM9Ttw,https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,Direct Row\n"

        assertEquals(
            listOf(ParsedSubscription("UC_x5XG1OV2P6uZZ5FSM9Ttw", "Chaîne Française")),
            parse(localized)
        )
        assertEquals(
            listOf(ParsedSubscription("UC_x5XG1OV2P6uZZ5FSM9Ttw", "Direct Row")),
            parse(headerless)
        )
    }

    @Test
    fun `extracts channel ID from URL column when column 0 is missing or invalid`() {
        val csv = """
            Channel Id,Channel Url,Channel Title
            ,https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,Fallback From Col 1
            https://www.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ,,URL In Col 0
            not_a_channel,https://example.com/nope,Invalid Row
        """.trimIndent()

        val parsed = parse(csv)

        assertEquals(
            listOf(
                ParsedSubscription("UC_x5XG1OV2P6uZZ5FSM9Ttw", "Fallback From Col 1"),
                ParsedSubscription("UCBJycsmduvYEL83R_U4JriQ", "URL In Col 0")
            ),
            parsed
        )
    }

    @Test
    fun `deduplicates channels preserving order and upgrading blank title`() {
        val csv = """
            Channel Id,Channel Url,Channel Title
            UC_x5XG1OV2P6uZZ5FSM9Ttw,https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,
            UCBJycsmduvYEL83R_U4JriQ,https://www.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ,MKBHD
            UC_x5XG1OV2P6uZZ5FSM9Ttw,https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,Google Developers
            UCBJycsmduvYEL83R_U4JriQ,https://www.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ,Duplicate Title Ignored
        """.trimIndent()

        val parsed = parse(csv)

        assertEquals(2, parsed.size)
        assertEquals(ParsedSubscription("UC_x5XG1OV2P6uZZ5FSM9Ttw", "Google Developers"), parsed[0])
        assertEquals(ParsedSubscription("UCBJycsmduvYEL83R_U4JriQ", "MKBHD"), parsed[1])
    }

    @Test
    fun `returns empty list for blank or malformed CSV`() {
        assertTrue(parse("").isEmpty())
        assertTrue(parse("   \n\n  ").isEmpty())
        assertTrue(parse("just,some,random,text").isEmpty())
    }
}
