package no.synth.homeywidget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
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
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import no.synth.homeywidget.MainActivity
import no.synth.homeywidget.R
import no.synth.homeywidget.app
import no.synth.homeywidget.data.HomeySnapshot
import no.synth.homeywidget.data.hasLocalNetworkAccess
import no.synth.homeywidget.homey.formatValue
import no.synth.homeywidget.homey.levelFraction
import no.synth.homeywidget.homey.powerCapability
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.deviceCapability
import no.synth.homeywidget.model.drawable
import no.synth.homeywidget.ui.shortText

class HomeyPanelWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.app
        val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val initial = app.configStore.current()
        coroutineScope {
            if (context.hasLocalNetworkAccess()) launch { app.homey.refresh(maxAgeMs = 20_000) }
            provideContent {
                val config by app.configStore.config.collectAsState(initial)
                val snapshot by app.homey.snapshot.collectAsState()
                GlanceTheme {
                    WidgetContent(context, widgetId, config, snapshot)
                }
            }
        }
    }
}

private val TileIdKey = ActionParameters.Key<String>("tileId")
private val LevelKey = ActionParameters.Key<Double>("level")
private val SideKey = ActionParameters.Key<String>("side")

@Composable
private fun WidgetContent(context: Context, widgetId: Int, config: AppConfig, snapshot: HomeySnapshot) {
    val panel = config.panel(config.widgetPanels[widgetId])
    Box(
        modifier = GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(20.dp).padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            !context.hasLocalNetworkAccess() -> Message(
                "Open the app to allow local network access",
                GlanceModifier.clickable(actionStartActivity<MainActivity>()),
            )
            config.connection == null -> Message(
                "Open the app to connect to your Homey",
                GlanceModifier.clickable(actionStartActivity<MainActivity>()),
            )
            panel == null -> Message(
                "Tap to choose a panel",
                GlanceModifier.clickable(
                    actionStartActivity(
                        Intent(context, WidgetConfigureActivity::class.java)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                    )
                ),
            )
            panel.tiles.isEmpty() -> Message(
                "${panel.name} has no buttons yet. Tap to add some.",
                GlanceModifier.clickable(actionStartActivity(MainActivity.editPanelIntent(context, panel.id))),
            )
            else -> PanelGrid(context, panel, snapshot)
        }
    }
}

@Composable
private fun Message(text: String, modifier: GlanceModifier) {
    Text(
        text = text,
        modifier = modifier.fillMaxWidth().padding(8.dp),
        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, textAlign = TextAlign.Center),
    )
}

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
        if (used + span > columns) {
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

private val TileWidth = 72.dp
private val TileHeight = 72.dp

/** Segment [i] of [count] (1-based) sets an even step from 0 to 1, so the first one is 0%. */
internal fun segmentLevel(i: Int, count: Int): Double = (i - 1).toDouble() / (count - 1)

/** Segments to fill for [level] (0..1): the nearest segment and all below it. Null (off or unknown) fills none. */
internal fun filledSegments(level: Double?, count: Int): Int =
    if (level == null) 0 else kotlin.math.round(level * (count - 1)).toInt() + 1

@Composable
private fun PanelGrid(context: Context, panel: Panel, snapshot: HomeySnapshot) {
    val size = LocalSize.current
    val showHeader = size.height >= 140.dp
    val columns = ((size.width - 12.dp) / TileWidth).toInt().coerceAtLeast(1)
    val cell = (size.width - 12.dp) / columns
    val rows = layoutRows(panel.tiles, columns)
    Column(modifier = GlanceModifier.fillMaxSize()) {
        if (showHeader) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = (snapshot.failure ?: snapshot.error)?.let { "${panel.name} - ${it.shortText(context)}" } ?: panel.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
                Image(
                    provider = ImageProvider(R.drawable.ic_edit),
                    contentDescription = "Edit panel",
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
                    modifier = GlanceModifier.size(20.dp).clickable(
                        actionStartActivity(MainActivity.editPanelIntent(context, panel.id))
                    ),
                )
                Spacer(GlanceModifier.width(14.dp))
                Image(
                    provider = ImageProvider(R.drawable.ic_refresh),
                    contentDescription = "Refresh",
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
                    modifier = GlanceModifier.size(20.dp).clickable(actionRunCallback<RefreshCallback>()),
                )
            }
        }
        LazyColumn(modifier = GlanceModifier.defaultWeight()) {
            items(rows, itemId = { row -> row.first().id.hashCode().toLong() }) { row ->
                // Glance has only equal weights, so tiles get explicit widths in grid cells.
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    row.forEach { tile ->
                        val width = cell * tileSpan(tile, columns)
                        Box(GlanceModifier.width(width)) {
                            when (val action = tile.action) {
                                is TileAction.Slider -> SliderRow(tile, action, snapshot, sliderSegments(tileSpan(tile, columns), columns))
                                is TileAction.Rocker -> RockerRow(tile, action, snapshot)
                                else -> TileButton(tile, snapshot)
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class TileColors(val background: ColorProvider, val content: ColorProvider)

@Composable
private fun tileColors(failed: Boolean, active: Boolean?, available: Boolean = true): TileColors = when {
    failed -> TileColors(GlanceTheme.colors.errorContainer, GlanceTheme.colors.onErrorContainer)
    !available -> TileColors(GlanceTheme.colors.surfaceVariant, GlanceTheme.colors.onSurfaceVariant)
    active == true -> TileColors(GlanceTheme.colors.primary, GlanceTheme.colors.onPrimary)
    else -> TileColors(GlanceTheme.colors.secondaryContainer, GlanceTheme.colors.onSecondaryContainer)
}

@Composable
private fun TileButton(tile: Tile, snapshot: HomeySnapshot) {
    val state = tile.action.deviceCapability?.let { (device, capability) ->
        snapshot.devices[device]?.capabilitiesObj?.get(capability)
    }
    // Only tiles that show a boolean state light up; a "set" tile lights up when its value is current.
    val active: Boolean? = when (val action = tile.action) {
        is TileAction.Toggle -> state?.booleanValue
        is TileAction.SetValue -> state?.takeIf { it.getable }?.let { it.value == action.value }
        else -> null
    }
    val busy = tile.id in snapshot.busyTiles
    val available = tile.action.deviceCapability?.let { snapshot.devices[it.first]?.available } != false
    val colors = tileColors(tile.id in snapshot.failedTiles, active, available)
    val value = state?.takeIf { tile.action is TileAction.Step }?.let(::formatValue)

    Box(modifier = GlanceModifier.fillMaxWidth().height(TileHeight).padding(3.dp)) {
        Column(
            modifier = GlanceModifier.fillMaxSize().background(colors.background).cornerRadius(16.dp).padding(4.dp)
                .clickable(actionRunCallback<RunTileCallback>(actionParametersOf(TileIdKey to tile.id))),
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
            TileText(if (busy) "..." else value ?: tile.label, colors.content)
        }
    }
}

/** Label with level on top (tap toggles power), a bar of [segments] tappable steps from 0 to 100% below. */
@Composable
private fun SliderRow(tile: Tile, action: TileAction.Slider, snapshot: HomeySnapshot, segments: Int) {
    val device = snapshot.devices[action.deviceId]
    val state = device?.capabilitiesObj?.get(action.capabilityId)
    val power = device?.let(::powerCapability)
    val powerValue = power?.let { device.capabilitiesObj[it]?.booleanValue }
    // volume_mute is "on" when muted, so the speaker is active when it is false.
    val active: Boolean? = when (power) {
        "onoff" -> powerValue
        "volume_mute" -> powerValue?.not()
        else -> null
    }
    val filled = filledSegments(if (active == false) null else levelFraction(state), segments)
    val colors = tileColors(tile.id in snapshot.failedTiles, active)
    val busy = tile.id in snapshot.busyTiles
    val text = when {
        busy -> "${tile.label}  ..."
        state != null -> "${tile.label}  ${if (active == false) "off" else formatValue(state).orEmpty()}"
        else -> tile.label
    }

    Box(modifier = GlanceModifier.fillMaxWidth().padding(3.dp)) {
        Column(
            modifier = GlanceModifier.fillMaxWidth().background(GlanceTheme.colors.secondaryContainer).cornerRadius(16.dp)
                .padding(6.dp),
        ) {
            // The label is the power button.
            Text(
                text = text,
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 2.dp)
                    .clickable(actionRunCallback<RunTileCallback>(actionParametersOf(TileIdKey to tile.id))),
                style = TextStyle(
                    color = if (tile.id in snapshot.failedTiles) GlanceTheme.colors.error else GlanceTheme.colors.onSecondaryContainer,
                    fontSize = 13.sp,
                ),
            )
            Spacer(GlanceModifier.height(2.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                for (i in 1..segments) {
                    // The full 40dp cell takes the tap; the visible bar is inset.
                    Box(
                        modifier = GlanceModifier.defaultWeight().height(40.dp).padding(horizontal = 1.dp, vertical = 4.dp)
                            .clickable(
                                actionRunCallback<SetLevelCallback>(
                                    actionParametersOf(TileIdKey to tile.id, LevelKey to segmentLevel(i, segments))
                                )
                            ),
                    ) {
                        Spacer(
                            GlanceModifier.fillMaxSize().cornerRadius(6.dp).background(
                                if (i <= filled) GlanceTheme.colors.primary else GlanceTheme.colors.surfaceVariant
                            )
                        )
                    }
                }
            }
        }
    }
}

/** Label (with the value for a step) on top, like a slider, and a down half and an up half below. */
@Composable
private fun RockerRow(tile: Tile, action: TileAction.Rocker, snapshot: HomeySnapshot) {
    val state = action.up.deviceCapability?.let { (device, capability) ->
        snapshot.devices[device]?.capabilitiesObj?.get(capability)
    }
    val value = state?.takeIf { action.up is TileAction.Step }?.let(::formatValue)
    val failed = tile.id in snapshot.failedTiles
    val busy = tile.id in snapshot.busyTiles
    val volume = (action.up.deviceCapability?.second ?: "").contains("volume")
    Box(modifier = GlanceModifier.fillMaxWidth().padding(3.dp)) {
        Column(
            modifier = GlanceModifier.fillMaxWidth().background(GlanceTheme.colors.secondaryContainer).cornerRadius(16.dp)
                .padding(6.dp),
        ) {
            Text(
                text = when {
                    busy -> "${tile.label}  ..."
                    value != null -> "${tile.label}  $value"
                    else -> tile.label
                },
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 2.dp),
                style = TextStyle(
                    color = if (failed) GlanceTheme.colors.error else GlanceTheme.colors.onSecondaryContainer,
                    fontSize = 13.sp,
                ),
            )
            Spacer(GlanceModifier.height(4.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                RockerHalf(tile, "down", if (volume) R.drawable.ic_volume_down else R.drawable.ic_minus, "Down")
                Spacer(GlanceModifier.width(6.dp))
                RockerHalf(tile, "up", if (volume) R.drawable.ic_volume_up else R.drawable.ic_plus, "Up")
            }
        }
    }
}

@Composable
private fun RowScope.RockerHalf(tile: Tile, side: String, icon: Int, description: String) {
    Box(
        // Same colours as filled slider segments and active tiles.
        modifier = GlanceModifier.defaultWeight().height(44.dp).background(GlanceTheme.colors.primary)
            .cornerRadius(12.dp)
            .clickable(actionRunCallback<RunTileCallback>(actionParametersOf(TileIdKey to tile.id, SideKey to side))),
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

@Composable
private fun TileText(text: String, color: ColorProvider) {
    Text(
        text = text,
        maxLines = 1,
        style = TextStyle(color = color, fontSize = 11.sp, textAlign = TextAlign.Center),
    )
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
        val rocker = tile.action as? TileAction.Rocker
        val action = when (parameters[SideKey]) {
            "down" -> rocker?.down
            "up" -> rocker?.up
            else -> null
        } ?: tile.action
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

class RefreshCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        context.app.homey.refresh()
        HomeyPanelWidget().updateAll(context)
    }
}
