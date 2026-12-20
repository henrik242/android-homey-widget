package no.synth.homeywidget.model

/** Edits to the saved configuration. Pure, so that they are easy to test. */

fun AppConfig.withPanel(panel: Panel): AppConfig = copy(panels = panels + panel)

/** Removes the panel and the widget assignments that show it. */
fun AppConfig.withoutPanel(panelId: String): AppConfig = copy(
    panels = panels.filterNot { it.id == panelId },
    widgetPanels = widgetPanels.filterValues { it != panelId },
)

fun AppConfig.editPanel(panelId: String, transform: (Panel) -> Panel): AppConfig =
    copy(panels = panels.map { if (it.id == panelId) transform(it) else it })

/** Replaces the tile with the same id, or adds it at the end. */
fun Panel.withTile(tile: Tile): Panel {
    val index = tiles.indexOfFirst { it.id == tile.id }
    return copy(tiles = if (index < 0) tiles + tile else tiles.toMutableList().also { it[index] = tile })
}

/** Puts a removed tile back at [index], or at the end if the panel is shorter now. */
fun Panel.withTileAt(tile: Tile, index: Int): Panel =
    if (tiles.any { it.id == tile.id }) this
    else copy(tiles = tiles.toMutableList().apply { add(index.coerceIn(0, size), tile) })

fun Panel.withoutTile(tileId: String): Panel = copy(tiles = tiles.filterNot { it.id == tileId })

/** Moves a tile [by] places; a move past either end changes nothing. */
fun Panel.moveTile(tileId: String, by: Int): Panel {
    val from = tiles.indexOfFirst { it.id == tileId }
    val to = from + by
    if (from < 0 || to !in tiles.indices) return this
    return copy(tiles = tiles.toMutableList().also { it.add(to, it.removeAt(from)) })
}

/**
 * The tiles in the order of [ids], after a drag. Tiles not in [ids] keep their place at the end, so
 * that a tile added during the drag is not lost.
 */
fun Panel.withTileOrder(ids: List<String>): Panel {
    val byId = tiles.associateBy { it.id }
    val ordered = ids.mapNotNull(byId::get)
    return copy(tiles = ordered + tiles.filterNot { it.id in ids })
}

/** The panels a user makes and any widget can show; not the buttons of a small widget. */
val AppConfig.sharedPanels: List<Panel> get() = panels.filter { it.slots == null }

/** Keeps only the assignments of widgets that still exist. */
fun AppConfig.keepWidgets(live: Set<Int>): AppConfig = withoutWidgets(widgetPanels.keys - live)

/** Forgets removed widgets, and the buttons of small widgets that no widget shows now. */
fun AppConfig.withoutWidgets(gone: Set<Int>): AppConfig {
    val kept = widgetPanels - gone
    val shown = kept.values.toSet()
    val keptPanels = panels.filter { it.slots == null || it.id in shown }
    return if (kept.size == widgetPanels.size && keptPanels.size == panels.size) this
    else copy(panels = keptPanels, widgetPanels = kept)
}

/** Gives a small widget its own panel with room for [slots] buttons, unless it has one. */
fun AppConfig.withSmallWidget(widgetId: Int, slots: Int, newId: String, name: String): AppConfig {
    if (panel(widgetPanels[widgetId])?.slots != null) return this
    return copy(panels = panels + Panel(newId, name, slots = slots), widgetPanels = widgetPanels + (widgetId to newId))
}
