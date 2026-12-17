package com.alcyon.glyphanki.anki

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import androidx.core.net.toUri
import com.alcyon.glyphanki.prefs.FieldPreferences
import com.alcyon.glyphanki.parser.HtmlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Public provider contract: Anki-Android/api/src/main/java/com/ichi2/anki/FlashCardsContract.kt
// Use the schedule endpoint for both selection and grading. Never modify the user's selected deck.
class AnkiRepository(context: Context) {
    private val resolver = context.contentResolver
    private val base = "content://${requireNotNull(AnkiAccessManager(context).packageName)}.flashcards"
    private val prefs = FieldPreferences(context)
    private val display = context.getSharedPreferences("display_prefs", Context.MODE_PRIVATE)
    private val models = mutableMapOf<Long, List<String>>()

    private fun query(path: String, vararg columns: String, deck: Long? = null): Cursor =
        checkNotNull(resolver.query(
            "$base/$path".toUri(), columns,
            deck?.let { "deckID=?,limit=?" }, deck?.let { arrayOf(it.toString(), "1") }, null
        )) { "AnkiDroid provider unavailable" }

    suspend fun listDecks(): List<Deck> = withContext(Dispatchers.IO) {
        // Older providers can reject additional columns. Keep basic review usable on those builds.
        val cursor = try {
            query("decks", "deck_id", "deck_name", "deck_count")
        } catch (_: IllegalArgumentException) {
            query("decks", "deck_id", "deck_name")
        }
        cursor.use {
            val counts = it.getColumnIndex("deck_count")
            buildList {
                while (it.moveToNext()) {
                    val due = if (counts < 0) null else DueCounts.parse(it.getString(counts))
                    add(Deck(it.getLong(0), it.getString(1), due))
                }
            }
        }
    }

    suspend fun nextCard(deckId: Long): AnkiCard? = withContext(Dispatchers.IO) {
        val (note, ord) = query("schedule", "note_id", "ord", deck = deckId).use {
            if (!it.moveToFirst()) return@withContext null
            it.getLong(0) to it.getInt(1)
        }
        val (model, values) = query("notes/$note", "mid", "flds").use {
            check(it.moveToFirst())
            it.getLong(0) to it.getString(1).split('\u001f')
        }
        val names = models.getOrPut(model) {
            query("models/$model", "field_names").use {
                check(it.moveToFirst())
                it.getString(0).split('\u001f')
            }
        }
        val fields = Fields(names, values)
        var front = fields.firstText(prefs.getFrontFields())
        var back = fields.firstText(prefs.getBackFields(), definition = true)
        // Respect reversed templates and cloze cards when there is no explicit mapping.
        if (front == null || back == null) {
            query("notes/$note/cards/$ord", "question_simple", "answer_pure").use {
                check(it.moveToFirst())
                front = front ?: HtmlParser.extractTextFromHtml(it.getString(0).orEmpty())
                back = back ?: HtmlParser.extractDefinitionSummary(it.getString(1).orEmpty())
            }
        }
        val question = front.orEmpty()
        val answer = back.orEmpty()
        val frontAudio = fields.audio(prefs.getFrontAudioFields())
        val backAudio = fields.audio(prefs.getBackAudioFields())
        // Freeze both sides together. A preference change must never reverse audio independently.
        if (display.getBoolean("reverse_mode", false)) {
            AnkiCard(note, ord, answer, question, backAudio, frontAudio)
        } else {
            AnkiCard(note, ord, question, answer, frontAudio, backAudio)
        }
    }

    // An ambiguous failure might already have committed. Never retry a write automatically.
    suspend fun answer(card: AnkiCard, ease: Int, elapsedMs: Long): Boolean = withContext(Dispatchers.IO) {
        val answer = ContentValues().apply {
            put("note_id", card.noteId)
            put("ord", card.cardOrd)
            put("answer_ease", ease)
            put("time_taken", elapsedMs.coerceAtLeast(1))
        }
        resolver.update("$base/schedule".toUri(), answer, null, null) == 1
    }
}
