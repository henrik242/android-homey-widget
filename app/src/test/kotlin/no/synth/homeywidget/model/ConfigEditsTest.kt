package no.synth.homeywidget.model

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ConfigEditsTest {
    private fun tile(id: String) = Tile(id, id, TileIcon.POWER, TileAction.SetValue("d", "onoff", JsonPrimitive(true)))
    private val panel = Panel("p", "Living room", listOf(tile("a"), tile("b"), tile("c")))
    private val config = AppConfig(panels = listOf(panel, Panel("q", "Hall")), widgetPanels = mapOf(1 to "p", 2 to "q", 3 to "p"))

    private fun Panel.ids() = tiles.map { it.id }

    @Test
    fun `deleting a panel removes its widget assignments`() {
        val result = config.withoutPanel("p")
        assertEquals(listOf("q"), result.panels.map { it.id })
        assertEquals(mapOf(2 to "q"), result.widgetPanels)
    }

    @Test
    fun `editPanel changes only that panel`() {
        val result = config.editPanel("q") { it.copy(name = "Entrance") }
        assertEquals(listOf("Living room", "Entrance"), result.panels.map { it.name })
    }

    @Test
    fun `withTile replaces in place or appends`() {
        assertEquals("new", panel.withTile(tile("b").copy(label = "new")).tiles[1].label)
        assertEquals(listOf("a", "b", "c", "d"), panel.withTile(tile("d")).ids())
    }

    @Test
    fun `withTileAt puts a tile back once`() {
        val removed = panel.withoutTile("b")
        assertEquals(listOf("a", "b", "c"), removed.withTileAt(tile("b"), 1).ids())
        assertEquals(listOf("a", "c", "b"), removed.withTileAt(tile("b"), 9).ids())
        assertSame(panel, panel.withTileAt(tile("b"), 0))
    }

    @Test
    fun `withoutTile removes it`() {
        assertEquals(listOf("a", "c"), panel.withoutTile("b").ids())
    }

    @Test
    fun `moveTile moves within bounds and ignores moves past the ends`() {
        assertEquals(listOf("b", "a", "c"), panel.moveTile("b", -1).ids())
        assertEquals(listOf("a", "c", "b"), panel.moveTile("b", 1).ids())
        assertSame(panel, panel.moveTile("a", -1))
        assertSame(panel, panel.moveTile("c", 1))
        assertSame(panel, panel.moveTile("missing", 1))
    }

    @Test
    fun `withTileOrder follows the dragged order and keeps tiles it does not know`() {
        assertEquals(listOf("c", "a", "b"), panel.withTileOrder(listOf("c", "a", "b")).ids())
        assertEquals(listOf("b", "a", "c"), panel.withTileOrder(listOf("b", "a", "gone")).ids())
    }

    @Test
    fun `keepWidgets drops removed widgets and returns the same config when nothing changes`() {
        assertEquals(mapOf(1 to "p"), config.keepWidgets(setOf(1)).widgetPanels)
        assertSame(config, config.keepWidgets(setOf(1, 2, 3, 4)))
    }

    @Test
    fun `a small widget gets its own panel once, and it goes with the widget`() {
        val withSmall = config.withSmallWidget(9, 2, "s", "Small")
        assertEquals("s", withSmall.widgetPanels[9])
        assertEquals(2, withSmall.panel("s")?.slots)
        assertEquals(listOf("p", "q"), withSmall.sharedPanels.map { it.id })
        assertSame(withSmall, withSmall.withSmallWidget(9, 2, "other", "Small"))
        val gone = withSmall.withoutWidgets(setOf(9))
        assertEquals(listOf("p", "q"), gone.panels.map { it.id })
        assertEquals(config.widgetPanels, gone.widgetPanels)
    }
}
