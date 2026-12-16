package com.alcyon.glyphanki.prefs

import android.content.Context
import androidx.core.content.edit

class FieldPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("field_prefs", Context.MODE_PRIVATE)

    // Old releases stored unordered sets. An explicitly empty ordered list means "use the template".
    private fun read(key: String, defaults: List<String>): MutableList<String> {
        val ordered = prefs.getString("${key}_list", null)
        if (ordered != null) return ordered.split(SEP).filter { it.isNotBlank() }.toMutableList()
        val legacy = prefs.getStringSet(key, null)
        return if (legacy.isNullOrEmpty()) defaults.toMutableList() else legacy.toMutableList()
    }

    private fun write(key: String, names: List<String>) = prefs.edit {
        val cleaned = names.map { it.trim() }.filter { it.isNotBlank() }
        putString("${key}_list", cleaned.joinToString(SEP))
        if (key == FRONT || key == BACK) putStringSet(key, cleaned.toSet())
    }

    fun getFrontFields() = read(FRONT, DEFAULT_FRONT)
    fun getBackFields() = read(BACK, DEFAULT_BACK)
    fun getFrontAudioFields() = read(FRONT_AUDIO, DEFAULT_FRONT_AUDIO)
    fun getBackAudioFields() = read(BACK_AUDIO, DEFAULT_BACK_AUDIO)

    fun setFrontFields(names: List<String>) = write(FRONT, names)
    fun setBackFields(names: List<String>) = write(BACK, names)
    fun setFrontAudioFields(names: List<String>) = write(FRONT_AUDIO, names)
    fun setBackAudioFields(names: List<String>) = write(BACK_AUDIO, names)

    companion object {
        private const val FRONT = "front_fields"
        private const val BACK = "back_fields"
        private const val FRONT_AUDIO = "front_audio_fields"
        private const val BACK_AUDIO = "back_audio_fields"
        private const val SEP = "\u001F"
        val DEFAULT_FRONT = listOf("Word", "Expression")
        val DEFAULT_BACK = listOf("Glossary", "PrimaryDefinition", "Meaning")
        val DEFAULT_FRONT_AUDIO = listOf("Audio", "WordAudio")
        val DEFAULT_BACK_AUDIO = listOf("Sentence-Audio", "SentenceAudio")
    }
}
