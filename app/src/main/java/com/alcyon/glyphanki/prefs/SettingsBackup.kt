package com.alcyon.glyphanki.prefs

import android.content.Context
import androidx.core.content.edit
import com.alcyon.glyphanki.glyph.LATIN_DEFAULT
import com.alcyon.glyphanki.glyph.MIXED_DEFAULT
import com.alcyon.glyphanki.glyph.THIN_TEXT
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.InputStream

internal const val BLACK_SCREEN = "black_screen"
internal const val HIDE_OVERLAYS = "hide_overlays"

/** Only portable preferences. Never copy a deck, review history, folder URI or permission. */
internal class SettingsBackup private constructor(
    private val fields: List<List<String>>,
    private val audio: Boolean,
    private val flags: Map<String, Boolean>,
    private val sizes: Map<String, Int>,
    private val speeds: Map<String, Int>
) {
    fun restore(context: Context) {
        with(FieldPreferences(context)) {
            setFrontFields(fields[0])
            setBackFields(fields[1])
            setFrontAudioFields(fields[2])
            setBackAudioFields(fields[3])
        }
        MediaPreferences(context).setAudioEnabled(audio)
        context.getSharedPreferences("display_prefs", Context.MODE_PRIVATE).edit {
            flags.forEach { (key, value) -> putBoolean(key, value) }
            sizes.forEach { (key, value) -> putFloat(key, value.toFloat()) }
            speeds.forEach { (key, value) -> putInt(key, value) }
        }
    }

    companion object {
        private const val MAX_BYTES = 65536
        private val groups = listOf("front", "back", "frontAudio", "backAudio")
        private val toggles = mapOf("reverse_mode" to false, "dim_screen_during_session" to true,
            THIN_TEXT to true, HIDE_OVERLAYS to true)
        private val fonts = mapOf("font_ascii" to LATIN_DEFAULT, "font_bitmap" to MIXED_DEFAULT)
        private val scroll = mapOf("scroll_ascii" to 24, "scroll_bitmap" to 30)

        fun export(context: Context): ByteArray {
            val prefs = context.getSharedPreferences("display_prefs", Context.MODE_PRIVATE)
            val fields = with(FieldPreferences(context)) {
                listOf(getFrontFields(), getBackFields(), getFrontAudioFields(), getBackAudioFields())
            }
            val json = JSONObject().put("format", "GlyphAnki").put("version", 1)
            groups.zip(fields).forEach { (key, names) -> json.put(key, JSONArray(names)) }
            json.put("audio", MediaPreferences(context).isAudioEnabled())
            json.put(BLACK_SCREEN, prefs.getBoolean(BLACK_SCREEN, false))
            toggles.forEach { (key, default) -> json.put(key, prefs.getBoolean(key, default)) }
            fonts.forEach { (key, default) -> json.put(key, prefs.getFloat(key, default.toFloat()).toInt()) }
            scroll.forEach { (key, default) -> json.put(key, prefs.getInt(key, default)) }
            val bytes = json.toString(2).encodeToByteArray()
            read(bytes.inputStream()) // Only offer backups this version can restore.
            return bytes
        }

        /** Finish validation before asking for confirmation or changing any preferences. */
        fun read(input: InputStream): SettingsBackup {
            val bytes = input.readNBytes(MAX_BYTES + 1)
            require(bytes.size <= MAX_BYTES)
            val parser = JSONTokener(bytes.decodeToString(throwOnInvalidSequence = true))
            val json = parser.nextValue() as JSONObject
            require(parser.nextClean() == '\u0000' && json.get("format") == "GlyphAnki" && json.get("version") == 1)
            fun number(key: String, range: IntRange) = (json.get(key) as Int).also { require(it in range) }
            val fields = groups.map { key ->
                val array = json.getJSONArray(key)
                require(array.length() <= 128)
                List(array.length()) { i ->
                    val name = array.get(i) as String
                    require(name.length in 1..256 && name == name.trim() && name.none { it.isISOControl() })
                    name
                }
            }
            return SettingsBackup(fields, json.get("audio") as Boolean,
                toggles.mapValues { (key, _) -> json.get(key) as Boolean } +
                    if (json.has(BLACK_SCREEN)) mapOf(BLACK_SCREEN to json.get(BLACK_SCREEN) as Boolean) else emptyMap(),
                fonts.mapValues { (key, _) -> number(key, 6..18) },
                scroll.mapValues { (key, _) -> number(key, 10..60) })
        }
    }
}
