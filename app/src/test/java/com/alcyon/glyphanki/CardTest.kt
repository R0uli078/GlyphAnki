package com.alcyon.glyphanki

import com.alcyon.glyphanki.anki.Fields
import com.alcyon.glyphanki.anki.audioFile
import com.alcyon.glyphanki.parser.HtmlParser
import org.junit.Assert.*
import org.junit.Test

class CardTest {
    @Test fun fieldsHonorPriorityAndIgnoreBlankValues() {
        val fields = Fields(listOf("Word", "Front", "Expression"), listOf("", "front", "語"))
        assertEquals("語", fields.firstText(listOf("word", "expression", "Front")))
        assertNull(fields.firstText(listOf("Missing")))
        assertNull(Fields(listOf("Word"), emptyList()).firstText(listOf("Word")))
    }

    @Test fun extractOnlyAudioFileNames() {
        assertEquals("日.mp3", audioFile("[sound:dir/日.mp3]"))
        assertEquals("one.ogg", audioFile("<audio><source src='one.ogg'></audio>"))
        assertNull(audioFile("<img src='x.jpg'>"))
    }

    @Test fun textPreservesMeaningAndRemovesSoundTags() {
        assertEquals("A & B", HtmlParser.extractTextFromHtml("A &amp; B [sound:a.mp3]"))
        assertEquals("漢字", HtmlParser.extractTextFromHtml("<script>bad()</script><b>漢字</b>"))
        assertEquals("salt and pepper (food)", HtmlParser.extractDefinitionSummary("<div>salt and pepper (food)</div>"))
    }

    @Test fun dictionaryGlossAvoidsExamples() {
        val html = """<ul data-sc-content="glossary"><li>castle</li><li>palace</li></ul>
            <div data-sc-content="example-sentence">Example text</div>"""
        assertEquals("castle", HtmlParser.extractDefinitionSummary(html))
    }

    @Test fun prioritySkipsInvisibleMarkupAndUnusableAudio() {
        val fields = Fields(
            listOf("Word", "Front", "Expression", "Audio", "WordAudio"),
            listOf("<div>&nbsp;<br>\u200B</div>", "[sound:only.mp3]", "<b>猫</b>", "n/a", "[sound:猫.ogg]")
        )
        assertEquals("猫", fields.firstText(listOf("Word", "Front", "Expression")))
        assertEquals("猫.ogg", fields.audio(listOf("Audio", "WordAudio")))
        assertNull(audioFile("<audio src='https://invalid.example/song.mp3'>"))
        assertNull(audioFile("photo.jpg"))
    }

    @Test fun definitionSkipsFieldsThatOnlyContainLabels() {
        val fields = Fields(listOf("Glossary", "Meaning"),
            listOf("<span data-sc-content='pos'>noun</span>", "ice cream"))
        assertEquals("ice cream", fields.firstText(listOf("Glossary", "Meaning"), definition = true))
    }

    @Test fun unrenderedClozeCannotLeakAnswersFromMappedFields() {
        val fields = Fields(listOf("Word", "Other"), listOf("{{c2::秘密::hint}}", "another answer"))
        assertNull(fields.firstText(listOf("Word", "Other")))
    }

    @Test fun preserveLiteralMarkupAndDeferEncodedClozeToTheTemplate() {
        val fields = Fields(listOf("Word", "Question"), listOf("&lt;tag&gt;", "&#123;&#123;c1::answer}}"))
        assertEquals("<tag>", fields.firstText(listOf("Word")))
        assertNull(fields.firstText(listOf("Question", "Word")))
    }

    @Test fun keepMathSpacingAndHiddenTextOutOfAnswers() {
        assertEquals("1 < 3 & 4 > 2", HtmlParser.extractTextFromHtml("1 < 3 &amp; 4 > 2"))
        assertEquals("left right", HtmlParser.extractTextFromHtml("left\n  [sound:x.mp3] right"))
        assertEquals("only", HtmlParser.extractTextFromHtml("<span hidden>no</span>only"))
    }

    @Test fun multilingualGlossesPreserveQualifiersAndWordBoundaries() {
        val html = """<div class="dict-group__glossary">
            <ul data-sc-content="glossary"><li>formation (school)</li><li>other</li></ul>
            <ul data-sc-content="glossary"><li>水と氷</li></ul>
            <ul data-sc-content="glossary"><li></li><li>ice cream</li></ul></div>"""
        assertEquals("formation (school), 水と氷, ice cream", HtmlParser.extractDefinitionSummary(html))
        assertEquals("salt and pepper", HtmlParser.extractDefinitionSummary("<div class='dict-group__glossary'>salt and pepper</div>"))
    }
}
