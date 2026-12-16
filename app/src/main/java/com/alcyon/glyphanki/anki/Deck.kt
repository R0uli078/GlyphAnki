package com.alcyon.glyphanki.anki

import org.json.JSONArray
import org.json.JSONException

data class Deck(val id: Long, val name: String, val counts: DueCounts?)

/** The provider's deck_count array is ordered learn, review, new. A missing count isn't zero. */
data class DueCounts(val learning: Int, val review: Int, val new: Int) {
    val total: Long get() = new.toLong() + learning + review

    companion object {
        fun parse(value: String?): DueCounts? {
            if (value.isNullOrBlank()) return null
            return try {
                val counts = JSONArray(value)
                if (counts.length() != 3 || (0..2).any { counts.get(it) !is Int || counts.getInt(it) < 0 }) null
                else DueCounts(counts.getInt(0), counts.getInt(1), counts.getInt(2))
            } catch (_: JSONException) {
                null
            }
        }
    }
}
