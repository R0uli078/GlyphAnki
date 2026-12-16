package com.alcyon.glyphanki.anki

import com.alcyon.glyphanki.parser.HtmlParser
import org.jsoup.Jsoup

/** Names and values are parallel lists, separated by the Anki field delimiter. */
internal class Fields(private val names: List<String>, private val values: List<String>) {
    private fun candidates(priority: List<String>): Sequence<String> {
        if (names.size != values.size) return emptySequence()
        return priority.asSequence().mapNotNull { candidate ->
            val index = names.indexOfFirst { it.equals(candidate, ignoreCase = true) }
            values.getOrNull(index)?.takeIf { it.isNotBlank() }
        }
    }

    fun first(priority: List<String>, definition: Boolean = false): String? = candidates(priority)
        .firstOrNull {
            val text = if (definition) HtmlParser.extractDefinitionSummary(it) else HtmlParser.extractTextFromHtml(it)
            text.isNotBlank()
        }
        ?.takeUnless(HtmlParser::needsTemplate)

    fun audio(priority: List<String>): String? = candidates(priority).firstNotNullOfOrNull(::audioFile)
}

private val sound = Regex("""\[sound:([^\]]+)]""", RegexOption.IGNORE_CASE)
private val audioExtensions = setOf(
    "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "amr", "webm", "mp4", "3gp",
    "m4b", "mpga", "weba", "mka", "mid", "midi", "ts", "3gpp", "awb"
)

internal fun audioFile(value: String?): String? {
    if (value.isNullOrBlank()) return null
    val source = sound.find(value)?.groupValues?.get(1)
        ?: if ('<' in value) Jsoup.parseBodyFragment(value).selectFirst("audio[src], audio source[src]")?.attr("src")
        else value
    if (source == null || "://" in source || source.startsWith("data:", ignoreCase = true)) return null
    return source.substringAfterLast('/').substringAfterLast('\\').trim()
        .takeIf { it.substringAfterLast('.', "").lowercase() in audioExtensions && it.none(Char::isISOControl) }
}
