package no.synth.homeywidget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import no.synth.homeywidget.MainActivity
import no.synth.homeywidget.R
import no.synth.homeywidget.app
import no.synth.homeywidget.data.HomeySnapshot
import no.synth.homeywidget.data.hasLocalNetworkAccess
import no.synth.homeywidget.homey.CapabilityState
import no.synth.homeywidget.homey.formatValue
import no.synth.homeywidget.homey.isVolume
import no.synth.homeywidget.homey.levelFraction
import no.synth.homeywidget.homey.powerOn
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.deviceCapability
import no.synth.homeywidget.model.drawable

/**
 * The widget. What it shows comes from the saved config; [slots] only picks the picker preview of a
 * small fixed-size widget.
 */
class HomeyPanelWidget(private val slots: Int? = null) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    // Without sizes the picker preview is laid out at a sliver of the widget's width. The launcher
    // picks the size that fits its preview box best.
    override val previewSizeMode = SizeMode.Responsive(
        if (slots == null) setOf(DpSize(160.dp, 160.dp), DpSize(240.dp, 170.dp), DpSize(320.dp, 200.dp))
        // A row of one cell, about as tall as a cell is wide. Small sizes too, so that one always fits
        // the launcher's preview box: Samsung's is under 60dp per cell.
        else setOf(48.dp, 56.dp, 64.dp, 80.dp, 96.dp).map { DpSize(it * slots + TileGap * (slots - 1), it) }.toSet(),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.app
        val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val initial = app.configStore.current()
        coroutineScope {
            if (initial.connection?.demo == true || context.hasLocalNetworkAccess()) {
                launch { app.homey.refresh(maxAgeMs = 20_000) }
            }
            provideContent {
                val config by app.configStore.config.collectAsState(initial)
                val snapshot by app.homey.snapshot.collectAsState()
                GlanceTheme {
                    WidgetContent(widgetId, config, snapshot)
                }
            }
        }
    }

    /** The picture in the widget picker (Android 15 and later). */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent {
            GlanceTheme {
                WidgetFrame {
                    val sample = PreviewSamples.panel(context)
                    val panel = slots?.let { n -> sample.copy(tiles = sample.tiles.filterNot { it.isWide }.take(n), slots = n) }
                    PanelGrid(panel ?: sample, PreviewSamples.snapshot(context))
                }
            }
        }
    }
}

private val TileIdKey = ActionParameters.Key<String>("tileId")
private val LevelKey = ActionParameters.Key<Double>("level")
private val SideKey = ActionParameters.Key<String>("side")

/** The half of a rocker a tap is on. */
enum class RockerSide { DOWN, UP }

private fun TileAction.Rocker.half(side: RockerSide) = if (side == RockerSide.DOWN) down else up

private val TileWidth = 72.dp
/** Space between tiles and rows. There is none at the outer edge, so tiles use the full width. */
private val TileGap = 6.dp

/** The height of every tile: a button, a slider and a down and up pair. */
private val TileHeight = 72.dp

/** The corner of a tile. Controls inside a card use this less the card's 6dp padding, so the curves match. */
private val TileCorner = 24.dp

/** The least height for a two-line label under the icon. */
private val TwoLineTileHeight = 64.dp

/** The widget has no background of its own: the tiles sit on the wallpaper. */
@Composable
private fun WidgetFrame(content: @Composable () -> Unit) {
    Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun WidgetContent(widgetId: Int, config: AppConfig, snapshot: HomeySnapshot) {
    val context = LocalContext.current
    val panel = config.panel(config.widgetPanels[widgetId])
    val noAccess = config.connection?.demo != true && !context.hasLocalNetworkAccess()
    WidgetFrame {
        when {
            noAccess -> Message(
                context.getString(R.string.widget_no_permission),
                actionStartActivity<MainActivity>(),
            )
            config.connection == null -> Message(
                context.getString(R.string.widget_no_connection),
                actionStartActivity<MainActivity>(),
            )
            panel == null -> Message(
                context.getString(R.string.widget_choose_panel),
                actionStartActivity(
                    Intent(context, WidgetConfigureActivity::class.java)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                ),
            )
            panel.tiles.isEmpty() -> Message(
                if (panel.slots != null) context.getString(R.string.small_widget_empty)
                else context.getString(R.string.widget_empty_panel, panel.name),
                actionStartActivity(MainActivity.editPanelIntent(context, panel.id)),
            )
            else -> PanelGrid(panel, snapshot)
        }
    }
}

/** A message on its own background, so that it stays readable on any wallpaper. */
@Composable
private fun Message(text: String, onClick: Action) {
    Text(
        text = text,
        modifier = GlanceModifier.fillMaxWidth().background(GlanceTheme.colors.widgetBackground).cornerRadius(TileCorner)
            .padding(12.dp).clickable(onClick),
        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, textAlign = TextAlign.Center),
    )
}

@Composable
private fun PanelGrid(panel: Panel, snapshot: HomeySnapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val inner = size.width
    // A small widget is one row of its buttons, as tall as the widget.
    val small = panel.slots != null
    val columns = panel.slots ?: (inner / TileWidth).toInt().coerceAtLeast(1)
    val cell = (inner - TileGap * (columns - 1)) / columns
    // One height for all tiles, so that a row lines up. Large text needs taller tiles.
    val tileHeight = if (small) size.height else TileHeight * context.resources.configuration.fontScale.coerceAtLeast(1f)
    val rows = layoutRows(panel.tiles, columns).let { if (small) it.take(1) else it }
    // A small gap on top keeps the top row clear of the corners the launcher clips.
    Column(modifier = GlanceModifier.fillMaxSize().padding(top = if (small) 0.dp else TileGap)) {
        LazyColumn(modifier = GlanceModifier.defaultWeight()) {
            items(rows, itemId = ::rowId) { row ->
                // Glance has only equal weights, so tiles get explicit widths in grid cells.
                Row(modifier = GlanceModifier.fillMaxWidth().padding(top = if (row === rows.first()) 0.dp else TileGap)) {
                    row.forEachIndexed { index, tile ->
                        val span = tileSpan(tile, columns)
                        if (index > 0) Spacer(GlanceModifier.width(TileGap))
                        Box(GlanceModifier.width(cell * span + TileGap * (span - 1))) {
                            when (val action = tile.action) {
                                is TileAction.Slider -> SliderRow(tile, action, snapshot, sliderSegments(span, columns), tileHeight)
                                is TileAction.Rocker -> RockerRow(tile, action, snapshot, tileHeight)
                                else -> TileButton(tile, snapshot, tileHeight)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** True while the label of a tile whose tap failed blinks off. */
private fun HomeySnapshot.failed(tile: Tile): Boolean = tile.id in failedTiles

/** Hides a label but keeps its room, so that the tile does not change size when it blinks. */
private val Hidden = ColorProvider(Color.Transparent)

private data class TileColors(val background: ColorProvider, val content: ColorProvider)

@Composable
private fun tileColors(active: Boolean?, available: Boolean = true): TileColors = when {
    !available -> TileColors(GlanceTheme.colors.surfaceVariant, GlanceTheme.colors.onSurfaceVariant)
    active == true -> TileColors(GlanceTheme.colors.primary, GlanceTheme.colors.onPrimary)
    else -> TileColors(GlanceTheme.colors.secondaryContainer, GlanceTheme.colors.onSecondaryContainer)
}

private fun HomeySnapshot.state(tile: Tile): CapabilityState? =
    tile.action.deviceCapability?.let { (device, capability) -> devices[device]?.capabilitiesObj?.get(capability) }

/** The state of a tile in words, for TalkBack: "on", "locked", "35%". */
private fun stateWords(context: Context, tile: Tile, state: CapabilityState?, active: Boolean?): String? {
    val capability = tile.action.deviceCapability?.second
    return when {
        active == null -> state?.takeIf { tile.action is TileAction.Step }?.let(::formatValue)
        capability == "locked" -> context.getString(if (active) R.string.tile_state_locked else R.string.tile_state_unlocked)
        else -> context.getString(if (active) R.string.tile_state_on else R.string.tile_state_off)
    }
}

@Composable
private fun TileButton(tile: Tile, snapshot: HomeySnapshot, height: Dp) {
    val context = LocalContext.current
    val state = snapshot.state(tile)
    // Only tiles that show a boolean state light up; a "set" tile lights up when its value is current.
    val active: Boolean? = when (val action = tile.action) {
        is TileAction.Toggle -> state?.booleanValue
        is TileAction.SetValue -> state?.takeIf { it.getable }?.let { it.value == action.value }
        else -> null
    }
    val busy = tile.id in snapshot.busyTiles
    val failed = snapshot.failed(tile)
    val available = tile.action.deviceCapability?.let { snapshot.devices[it.first]?.available } != false
    val colors = tileColors(active, available)
    val value = state?.takeIf { tile.action is TileAction.Step }?.let(::formatValue)
    val description = listOfNotNull(
        tile.label,
        stateWords(context, tile, state, active),
        context.getString(R.string.tile_state_unavailable).takeUnless { available },
        context.getString(R.string.tile_state_failed).takeIf { failed },
    ).joinToString(", ")

    Box(modifier = GlanceModifier.fillMaxWidth().height(height)) {
        Column(
            modifier = GlanceModifier.fillMaxSize().background(colors.background).cornerRadius(TileCorner).padding(4.dp)
                .clickable(actionRunCallback<RunTileCallback>(actionParametersOf(TileIdKey to tile.id)))
                .semantics { contentDescription = description },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(tile.icon.drawable(active)),
                contentDescription = null,
                colorFilter = ColorFilter.tint(colors.content),
                modifier = GlanceModifier.size(24.dp),
            )
            Spacer(GlanceModifier.height(2.dp))
            Text(
                // Busy keeps the label, so that it is clear which tile is waiting.
                text = listOfNotNull(value ?: tile.label, BUSY.takeIf { busy }).joinToString(" "),
                // A short tile has room for the icon and one line only; a second would be cut in half.
                maxLines = if (height < TwoLineTileHeight) 1 else 2,
                style = TextStyle(color = if (failed) Hidden else colors.content, fontSize = 11.sp, textAlign = TextAlign.Center),
            )
        }
    }
}

private const val BUSY = "..."

/** The card a slider and a rocker share: a label line on top and the controls below. */
@Composable
private fun WideTile(
    tile: Tile,
    snapshot: HomeySnapshot,
    value: String?,
    onLabel: Action?,
    height: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val failed = snapshot.failed(tile)
    val busy = tile.id in snapshot.busyTiles
    Box(modifier = GlanceModifier.fillMaxWidth()) {
        Column(
            modifier = GlanceModifier.fillMaxWidth().height(height).background(GlanceTheme.colors.secondaryContainer)
                .cornerRadius(TileCorner).padding(6.dp),
        ) {
            val label = GlanceModifier.fillMaxWidth().padding(horizontal = 2.dp)
            Text(
                text = listOfNotNull(tile.label, value, BUSY.takeIf { busy }).joinToString("  "),
                maxLines = 1,
                modifier = if (onLabel != null) label.clickable(onLabel) else label,
                style = TextStyle(
                    color = if (failed) Hidden else GlanceTheme.colors.onSecondaryContainer,
                    fontSize = 13.sp,
                ),
            )
            content()
        }
    }
}

/** Label with level on top (tap toggles power), a bar of [segments] tappable steps from 0 to 100% below. */
@Composable
private fun SliderRow(tile: Tile, action: TileAction.Slider, snapshot: HomeySnapshot, segments: Int, height: Dp) {
    val context = LocalContext.current
    val device = snapshot.devices[action.deviceId]
    val state = device?.capabilitiesObj?.get(action.capabilityId)
    val on = device?.let(::powerOn)
    val filled = filledSegments(if (on == false) null else levelFraction(state), segments)
    val value = when {
        state == null -> null
        on == false -> context.getString(R.string.tile_state_off)
        else -> formatValue(state)
    }
    WideTile(tile, snapshot, value, actionRunCallback<RunTileCallback>(actionParametersOf(TileIdKey to tile.id)), height) {
        Spacer(GlanceModifier.height(2.dp))
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            for (i in 1..segments) {
                val level = segmentLevel(i, segments)
                val description = context.getString(R.string.segment_description, tile.label, (level * 100).toInt())
                // The full cell takes the tap; the visible bar is inset.
                Box(
                    modifier = GlanceModifier.defaultWeight().fillMaxHeight().padding(horizontal = 1.dp, vertical = 4.dp)
                        .clickable(
                            actionRunCallback<SetLevelCallback>(actionParametersOf(TileIdKey to tile.id, LevelKey to level))
                        )
                        .semantics { contentDescription = description },
                ) {
                    Spacer(
                        GlanceModifier.fillMaxSize().cornerRadius(8.dp).background(
                            if (i <= filled) GlanceTheme.colors.primary else GlanceTheme.colors.outline
                        )
                    )
                }
            }
        }
    }
}

/** Label (with the value for a step) on top, like a slider, and a down half and an up half below. */
@Composable
private fun RockerRow(tile: Tile, action: TileAction.Rocker, snapshot: HomeySnapshot, height: Dp) {
    val context = LocalContext.current
    val value = snapshot.state(tile)?.takeIf { action.up is TileAction.Step }?.let(::formatValue)
    val volume = action.up.deviceCapability?.second?.let(::isVolume) == true
    WideTile(tile, snapshot, value, onLabel = null, height) {
        Spacer(GlanceModifier.height(4.dp))
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            RockerHalf(
                tile, RockerSide.DOWN, if (volume) R.drawable.ic_volume_down else R.drawable.ic_minus,
                context.getString(R.string.rocker_down, tile.label),
            )
            Spacer(GlanceModifier.width(6.dp))
            RockerHalf(
                tile, RockerSide.UP, if (volume) R.drawable.ic_volume_up else R.drawable.ic_plus,
                context.getString(R.string.rocker_up, tile.label),
            )
        }
    }
}

@Composable
private fun RowScope.RockerHalf(tile: Tile, side: RockerSide, @DrawableRes icon: Int, description: String) {
    Box(
        // Same colours as filled slider segments and active tiles.
        modifier = GlanceModifier.defaultWeight().fillMaxHeight().background(GlanceTheme.colors.primary)
            .cornerRadius(TileCorner - 6.dp)
            .clickable(actionRunCallback<RunTileCallback>(actionParametersOf(TileIdKey to tile.id, SideKey to side.name))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = description,
            colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary),
            modifier = GlanceModifier.size(24.dp),
        )
    }
}

private suspend fun tileFor(context: Context, glanceId: GlanceId, parameters: ActionParameters): Tile? {
    val tileId = parameters[TileIdKey] ?: return null
    val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
    val config = context.app.configStore.current()
    return config.panel(config.widgetPanels[widgetId])?.tiles?.firstOrNull { it.id == tileId }
}

/**
 * Runs a tap in the app scope and waits for it only as long as a broadcast may take. A slow Homey
 * or a long repeat then finishes in the background instead of being stopped part-way.
 */
private suspend fun runTap(context: Context, block: suspend (onShown: suspend () -> Unit) -> Unit) {
    val job = context.app.appScope.launch { block { HomeyPanelWidget().updateAll(context) } }
    withTimeoutOrNull(TAP_WAIT_MS) { job.join() }
}

/** Under the 10 s a foreground broadcast receiver may run. */
private const val TAP_WAIT_MS = 8_000L

class RunTileCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val tile = tileFor(context, glanceId, parameters) ?: return
        val side = parameters[SideKey]?.let { name -> RockerSide.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
        val action = side?.let { (tile.action as? TileAction.Rocker)?.half(it) } ?: tile.action
        runTap(context) { onShown -> context.app.homey.run(tile, action, onShown) }
    }
}

class SetLevelCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val tile = tileFor(context, glanceId, parameters) ?: return
        val level = parameters[LevelKey] ?: return
        runTap(context) { onShown -> context.app.homey.setLevel(tile, level, onShown) }
    }
}
