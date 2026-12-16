package com.alcyon.glyphanki.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.anki.Deck
import com.alcyon.glyphanki.databinding.DeckPickerBinding
import com.alcyon.glyphanki.databinding.DeckRowBinding
import java.text.Normalizer

internal val Deck.group: String get() = name.substringBeforeLast("::", "").replace("::", " / ")
internal val Deck.title: String get() = name.substringAfterLast("::")

/** Index the full path once per refresh. Keep IDs, original labels and provider order intact. */
internal class DeckIndex(private val decks: List<Deck>) {
    private val paths = decks.map { normalize(it.name) }

    fun find(query: String): List<Deck> {
        val terms = normalize(query).split(' ').filter(String::isNotEmpty)
        if (terms.isEmpty()) return decks
        return decks.filterIndexed { index, _ -> terms.all(paths[index]::contains) }
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD)
            .filterNot { it in '\u0300'..'\u036f' }
            .let { Normalizer.normalize(it, Normalizer.Form.NFC) }
            .replace("::", " ").replace('/', ' ')
}

internal data class DeckSearch(val query: String, val firstDeckId: Long?)

internal class DeckPicker(
    private val ui: DeckPickerBinding,
    private val choose: (Deck) -> Unit,
    close: () -> Unit
) : BaseAdapter() {
    private var index = DeckIndex(emptyList())
    private var visible = emptyList<Deck>()
    private var selectedId = -1L

    init {
        ui.deckResults.adapter = this
        ui.deckResults.setOnItemClickListener { _, _, position, _ -> visible.getOrNull(position)?.let(choose) }
        ui.closeDecks.setOnClickListener { close() }
        ui.clearSearch.setOnClickListener { ui.searchDecks.text.clear() }
        ui.searchDecks.doAfterTextChanged { filter() }
        ui.searchDecks.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH && visible.size == 1) {
                choose(visible.single())
                true
            } else false
        }
    }

    fun snapshot() = DeckSearch(
        ui.searchDecks.text.toString(), visible.getOrNull(ui.deckResults.firstVisiblePosition)?.id
    )

    fun show(decks: List<Deck>, selected: Deck, search: DeckSearch? = null) {
        index = DeckIndex(decks)
        selectedId = selected.id
        ui.root.isVisible = true
        ui.root.requestFocus()
        ui.searchDecks.setText(search?.query.orEmpty())
        ui.searchDecks.setSelection(ui.searchDecks.length())
        val first = search?.firstDeckId ?: selected.id
        ui.deckResults.setSelection(visible.indexOfFirst { it.id == first }.coerceAtLeast(0))
    }

    private fun filter() {
        val query = ui.searchDecks.text.toString()
        ui.clearSearch.isVisible = query.isNotEmpty()
        visible = index.find(query)
        ui.noMatches.isVisible = visible.isEmpty()
        ui.deckResults.isVisible = visible.isNotEmpty()
        notifyDataSetChanged()
        ui.deckResults.setSelection(0)
    }

    override fun getCount() = visible.size
    override fun getItem(position: Int) = visible[position]
    override fun getItemId(position: Int) = visible[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = if (convertView != null) DeckRowBinding.bind(convertView)
            else DeckRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
                .also { it.root.applyTypography() }
        val deck = getItem(position)
        val selected = deck.id == selectedId
        row.parentName.text = deck.group
        row.parentName.isVisible = row.parentName.text.isNotEmpty()
        row.deckName.text = deck.title
        row.deckName.setTextColor(parent.context.getColor(if (selected) R.color.due_review else R.color.white))
        row.selectedLabel.isVisible = selected
        row.dueLabel.isVisible = deck.counts != null
        row.dueLabel.text = deck.counts?.let { parent.context.getString(R.string.deck_due, it.total) }
        return row.root
    }
}
