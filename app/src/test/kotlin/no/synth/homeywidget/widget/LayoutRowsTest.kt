package no.synth.homeywidget.widget

import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutRowsTest {
    private fun button(id: String) = Tile(id, id, TileIcon.POWER, TileAction.SetValue("d", "onoff", JsonPrimitive(true)))
    private fun slider(id: String) = Tile(id, id, TileIcon.LIGHT, TileAction.Slider("d", "dim"))

    @Test
    fun rockersTakeTheirOwnRow() {
        val rocker = Tile("r", "r", TileIcon.SPEAKER, TileAction.Rocker(button("x").action, button("y").action))
        val rows = layoutRows(listOf(button("a"), rocker, button("b")), columns = 3).map { row -> row.map { it.id } }
        assertEquals(listOf(listOf("a"), listOf("r"), listOf("b")), rows)
    }

    @Test
    fun slidersTakeTheirOwnRow() {
        val tiles = listOf(button("a"), button("b"), slider("s"), button("c"), button("d"), button("e"), button("f"))
        val rows = layoutRows(tiles, columns = 3).map { row -> row.map { it.id } }
        assertEquals(listOf(listOf("a", "b"), listOf("s"), listOf("c", "d", "e"), listOf("f")), rows)
    }

    @Test
    fun narrowWideTilesShareRows() {
        val half = slider("s").copy(span = 2)
        val rows = layoutRows(listOf(button("a"), half, button("b"), button("c"), half.copy(id = "t")), columns = 3)
            .map { row -> row.map { it.id } }
        assertEquals(listOf(listOf("a", "s"), listOf("b", "c"), listOf("t")), rows)
        assertEquals(2, tileSpan(half, 3))
        assertEquals(2, tileSpan(half.copy(span = 3), 2))
        assertEquals(1, tileSpan(button("x").copy(span = 3), 3))
    }

    @Test
    fun narrowSlidersGetFewerSegments() {
        assertEquals(10, sliderSegments(3, 3))
        assertEquals(5, sliderSegments(2, 3))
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

    @Test
    fun emptyPanelHasNoRows() {
        assertEquals(emptyList<List<Tile>>(), layoutRows(emptyList(), 4))
    }

    @Test
    fun oneColumnPutsEveryTileOnItsOwnRow() {
        val rows = layoutRows(listOf(button("a"), slider("s").copy(span = 3), button("b")), 1)
        assertEquals(listOf(listOf("a"), listOf("s"), listOf("b")), rows.map { r -> r.map { it.id } })
        assertEquals(1, tileSpan(slider("s").copy(span = 3), 1))
    }

    @Test
    fun spanIsClampedToTheRow() {
        assertEquals(4, tileSpan(slider("s").copy(span = 9), 4))
        assertEquals(1, tileSpan(slider("s").copy(span = 0), 4))
        assertEquals(1, tileSpan(button("b").copy(span = 3), 4))
    }

    @Test
    fun rowIdDependsOnEveryTile() {
        val a = listOf(button("a"), button("b"))
        assertEquals(rowId(a), rowId(listOf(button("a"), button("b"))))
        assertTrue(rowId(a) != rowId(listOf(button("a"), button("c"))))
    }

    @Test(expected = IllegalArgumentException::class)
    fun oneSegmentIsRejected() {
        segmentLevel(1, 1)
    }
}
