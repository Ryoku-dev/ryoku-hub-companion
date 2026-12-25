package dev.ryoku.hub

import kotlin.concurrent.Volatile

// The English string is the key. A script collects the keys from tr/trf calls,
// so each call takes one plain string literal.

@Volatile private var table: Map<String, String> = emptyMap()

fun useTranslations(translations: Map<String, String>) { table = translations }

/** The catalogue for a phone language, or null for English. */
fun translationLanguage(language: String): String? = when (language) {
    "es", "de", "ru", "fr", "hi", "it" -> language
    "pt" -> "pt_BR"
    else -> null
}

/** "Open\u0004state" names a sense of a word; English shows the word. */
fun tr(text: String): String {
    table[text]?.takeIf { it.isNotEmpty() }?.let { return it }
    // catalogue keys may be stripped: look up the words and keep the padding
    val words = text.trim()
    if (words == text) return text.substringBefore('\u0004')
    val found = table[words]?.takeIf { it.isNotEmpty() } ?: return text.substringBefore('\u0004')
    return text.replace(words, found)
}

private val placeholder = Regex("%(?:(\\d+)\\$)?([sd%])")

/** [tr], then fills %s, %d and %1${'$'}s. A broken translation never throws. */
fun trf(text: String, vararg args: Any?): String {
    var next = 0
    return placeholder.replace(tr(text)) { match ->
        if (match.groupValues[2] == "%") "%" else {
            val index = match.groupValues[1].toIntOrNull()?.minus(1) ?: next++
            if (index in args.indices) args[index].toString() else match.value
        }
    }
}
