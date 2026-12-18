package no.synth.homeywidget.widget

import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutRowsTest {
    private fun button(id: String) = Tile(id, id, TileIcon.POWER, TileAction.SetValue("d", "onoff", JsonPrimitive(true)))
    private fun slider(id: String) = Tile(id, id, TileIcon.LIGHT, TileAction.Slider("d", "dim"))

    @Test
    fun slidersTakeTheirOwnRow() {
        val tiles = listOf(button("a"), button("b"), slider("s"), button("c"), button("d"), button("e"), button("f"))
        val rows = layoutRows(tiles, columns = 3).map { row -> row.map { it.id } }
        assertEquals(listOf(listOf("a", "b"), listOf("s"), listOf("c", "d", "e"), listOf("f")), rows)
    }

    @Test
    fun segmentsGoEvenlyFromZero() {
        assertEquals(listOf(0.0, 0.5, 1.0), (1..3).map { segmentLevel(it, 3) })
        assertEquals(0.0, segmentLevel(1, 10), 0.0)
        assertEquals(1.0, segmentLevel(10, 10), 0.0)
    }

    @Test
    fun fillMatchesTheSegmentThatSetTheLevel() {
        (1..10).forEach { i -> assertEquals(i, filledSegments(segmentLevel(i, 10), 10)) }
        assertEquals(0, filledSegments(null, 10))
    }
}
