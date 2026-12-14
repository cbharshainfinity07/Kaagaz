package com.kaagaz.app.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class VoiceChoiceTest {
    @Test
    fun prefersOfflineHindiThenIndianEnglishThenOtherEnglish() {
        val locales = listOf("en-US", "en-IN", "hi", "hi-IN").map(Locale::forLanguageTag)
        val sorted = locales.sortedBy { voicePriority(it, requiresNetwork = false, installed = true) }
        assertEquals(listOf("hi-IN", "hi", "en-IN", "en-US"), sorted.map(Locale::toLanguageTag))
    }

    @Test
    fun skipsNetworkVoicesMissingDownloadsAndUnrelatedLanguages() {
        assertNull(voicePriority(Locale.forLanguageTag("hi-IN"), requiresNetwork = true, installed = true))
        assertNull(voicePriority(Locale.forLanguageTag("en-IN"), requiresNetwork = false, installed = false))
        assertNull(voicePriority(Locale.JAPAN, requiresNetwork = false, installed = true))
    }
}
