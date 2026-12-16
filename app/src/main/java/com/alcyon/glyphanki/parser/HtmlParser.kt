package com.alcyon.glyphanki.parser

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/** Turn an Anki field into one line without loading any external media. */
object HtmlParser {
    private val soundTag = Regex("""\[(?:sound:|anki:play:)[^\]]+]""", RegexOption.IGNORE_CASE)
    private val spaces = Regex("""[\s\u00a0\u3000]+""")
    private val cloze = Regex("""\{\{c\d+::""", RegexOption.IGNORE_CASE)
    private val noise = listOf(
        "example-sentence", "extra-info", "xref", "xref-glossary", "attribution",
        "tags", "tag", "pos", "word-class", "label", "grammar", "flags", "forms"
    ).joinToString(", ") { "[data-sc-content=$it]" }

    private fun clean(text: String) = text.replace("\u200B", "").replace("\uFEFF", "")
        .replace(spaces, " ").trim()

    private fun body(html: String): Element = Jsoup.parseBodyFragment(html).body().apply {
        select("script, style, audio, video, template, [hidden], input").remove()
    }

    /** Raw cloze fields contain the answer. Ask AnkiDroid to render the selected ordinal. */
    fun needsTemplate(field: String) = cloze.containsMatchIn(field)

    fun extractTextFromHtml(raw: String): String {
        val html = raw.replace(soundTag, " ")
        val text = if ('<' in html) body(html).text() else Parser.unescapeEntities(html, false)
        return clean(text)
    }

    /** One gloss per dictionary sense. Keep phrases, qualifiers and non-Latin definitions intact. */
    fun extractDefinitionSummary(raw: String): String {
        if ("data-sc-" !in raw && "dict-group__glossary" !in raw) return extractTextFromHtml(raw)
        val root = body(raw.replace(soundTag, " "))
        root.select("$noise, [data-sc-code], .tag, .tag-chip, sup").remove()
        val senses = linkedSetOf<String>()
        fun addSense(element: Element) {
            val entries = element.children().filter { it.normalName() == "li" }
            val gloss = if (entries.isEmpty()) clean(element.text()) else {
                entries.firstNotNullOfOrNull { clean(it.text()).ifBlank { null } }.orEmpty()
            }
            if (gloss.isNotBlank()) senses.add(gloss)
        }
        // Dictionary groups may wrap multiple lists. Avoid adding both group and list text.
        for (element in root.select(".dict-group__glossary, [data-sc-content=glossary]")) {
            if (element.select("[data-sc-content=glossary]").none { it !== element }) addSense(element)
        }
        return if (senses.isEmpty()) clean(root.text()) else senses.joinToString(", ")
    }
}
