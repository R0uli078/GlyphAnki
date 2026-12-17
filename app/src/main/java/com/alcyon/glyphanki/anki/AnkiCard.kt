package com.alcyon.glyphanki.anki

/** A ready-to-display card. Parse HTML once, off the UI thread, before either side is shown. */
data class AnkiCard(
    val noteId: Long,
    val cardOrd: Int,
    val frontText: String,
    val backText: String,
    val frontAudioPath: String?,
    val backAudioPath: String?
)
