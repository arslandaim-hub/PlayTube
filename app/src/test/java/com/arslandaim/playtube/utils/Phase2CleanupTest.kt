/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2CleanupTest {

    private fun sampleVideo(title: String, uploader: String = "Regular Creator") = VideoItem(
        id = "vid_1234567",
        title = title,
        thumbnailUrl = "",
        uploaderName = uploader,
        uploaderUrl = null,
        viewCount = 1000L,
        uploadDate = null,
        rawUploadDate = null,
        duration = 120L
    )

    @Test
    fun `AiContentDetector flags explicit AI-generated and AI-slop titles and hashtags`() {
        assertTrue(AiContentDetector.isAiContent(sampleVideo("Ancient Rome AI Generated Documentary")))
        assertTrue(AiContentDetector.isAiContent(sampleVideo("Classic Rock Song (AI Cover)")))
        assertTrue(AiContentDetector.isAiContent(sampleVideo("Short Film Made With AI")))
        assertTrue(AiContentDetector.isAiContent(sampleVideo("Relaxing Beats #aigenerated")))
        assertTrue(AiContentDetector.isAiContent(sampleVideo("Viral Clip #aislop")))
    }

    @Test
    fun `AiContentDetector does not block legitimate coding, tech, and science videos`() {
        assertFalse(AiContentDetector.isAiContent(sampleVideo("Building an Android App with ChatGPT & Claude AI")))
        assertFalse(AiContentDetector.isAiContent(sampleVideo("GPT-4 Architecture Explained in 10 Minutes")))
        assertFalse(AiContentDetector.isAiContent(sampleVideo("Stable Diffusion & Midjourney Comparison for Artists")))
        assertFalse(AiContentDetector.isAiContent(sampleVideo("Weekly AI News Roundup", uploader = "Tech Daily Official")))
        assertFalse(AiContentDetector.isAiContent(sampleVideo("Transformer Math Explained", uploader = "DeepMind AI Labs")))
    }

    @Test
    fun `AiContentDetector flags explicitly AI-slop channels without blocking tech research channels`() {
        assertTrue(AiContentDetector.isAiChannel("AI Covers Official"))
        assertTrue(AiContentDetector.isAiChannel("Daily AI Stories"))
        assertTrue(AiContentDetector.isAiChannel("AI Generated Music"))

        assertFalse(AiContentDetector.isAiChannel("OpenAI Official"))
        assertFalse(AiContentDetector.isAiChannel("Google AI Labs"))
        assertFalse(AiContentDetector.isAiChannel("AI News Daily"))
    }

    @Test
    fun `PreferencesManager normalizes and resolves Content Country codes safely`() {
        assertEquals("GB", PreferencesManager.normalizeCountryCode(" gb "))
        assertEquals("PK", PreferencesManager.normalizeCountryCode("pk"))
        assertNull(PreferencesManager.normalizeCountryCode(null))
        assertNull(PreferencesManager.normalizeCountryCode(""))
        assertNull(PreferencesManager.normalizeCountryCode("USA"))
        assertNull(PreferencesManager.normalizeCountryCode("12"))

        // Explicit user choice wins over device locale
        assertEquals("JP", PreferencesManager.resolveContentCountryCode("jp", defaultLocaleCountry = "DE"))
        // Null/blank user choice falls back to device locale country
        assertEquals("DE", PreferencesManager.resolveContentCountryCode(null, defaultLocaleCountry = "de"))
        assertEquals("IN", PreferencesManager.resolveContentCountryCode("   ", defaultLocaleCountry = "IN"))
        // Missing/invalid both falls back to US
        assertEquals("US", PreferencesManager.resolveContentCountryCode(null, defaultLocaleCountry = ""))
        assertEquals("US", PreferencesManager.resolveContentCountryCode("invalid", defaultLocaleCountry = "999"))
    }
}
