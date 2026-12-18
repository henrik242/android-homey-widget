package no.synth.homeywidget.widget

import kotlin.math.round
import no.synth.homeywidget.model.Tile

/** Grid columns [tile] takes: 1 for a button, its span (at most the row) for a slider or rocker. */
internal fun tileSpan(tile: Tile, columns: Int): Int =
    if (tile.isWide) (tile.span ?: columns).coerceIn(1, columns) else 1

/** Tiles packed into rows of [columns], in order; a tile that does not fit starts a new row. */
internal fun layoutRows(tiles: List<Tile>, columns: Int): List<List<Tile>> {
    val rows = mutableListOf<List<Tile>>()
    var current = mutableListOf<Tile>()
    var used = 0
    for (tile in tiles) {
        val span = tileSpan(tile, columns)
        if (used + span > columns && current.isNotEmpty()) {
            rows += current
            current = mutableListOf()
            used = 0
        }
        current += tile
        used += span
    }
    if (current.isNotEmpty()) rows += current
    return rows
}

/** Level segments: 10 on a full row, 5 (25% apart) on a narrower slider so they stay tappable. */
internal fun sliderSegments(span: Int, columns: Int): Int = if (span >= columns) 10 else 5

/** Segment [i] of [count] (1-based) sets an even step from 0 to 1, so the first one is 0%. */
internal fun segmentLevel(i: Int, count: Int): Double {
    require(count >= 2) { "A slider needs at least two segments" }
    return (i - 1).toDouble() / (count - 1)
}

/** Segments to fill for [level] (0..1): the nearest segment and all below it. Null (off or unknown) fills none. */
internal fun filledSegments(level: Double?, count: Int): Int =
    if (level == null) 0 else round(level * (count - 1)).toInt() + 1

/** A stable LazyColumn id for a row, from all its tile ids. */
internal fun rowId(row: List<Tile>): Long =
    row.fold(1125899906842597L) { hash, tile -> 31 * hash + tile.id.hashCode() }
