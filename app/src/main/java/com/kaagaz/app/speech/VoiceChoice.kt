package com.kaagaz.app.speech

import java.util.Locale

internal enum class SpeechLanguage(val locale: Locale) {
    HINDI(Locale.forLanguageTag("hi-IN")),
    ENGLISH(Locale.forLanguageTag("en-IN")),
}

internal fun voicePriority(locale: Locale, requiresNetwork: Boolean, installed: Boolean): Int? {
    if (requiresNetwork || !installed) return null
    val language = SpeechLanguage.entries.firstOrNull { it.locale.language == locale.language } ?: return null
    return language.ordinal * 2 + if (locale.country == language.locale.country) 0 else 1
}
