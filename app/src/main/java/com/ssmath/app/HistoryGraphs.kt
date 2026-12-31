package com.ssmath.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

private const val MAX_HISTORY_GRAPH_ZOOM = 16

@Composable
internal fun MathHistoryFilters(
    history: List<PracticeResult>,
    filter: MathHistoryFilter,
    onFilterChange: (MathHistoryFilter) -> Unit
) {
    val activities = filter.activityOptions(history)
    val operations = filter.operationOptions(history)
    if (activities.isEmpty() && operations.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        if (activities.isNotEmpty()) {
            HistoryFilterRow("Activity", "history-activity",
                listOf<Pair<MathActivity?, String>>(null to "All") + activities.map { it to it.label },
                filter.activity) { onFilterChange(MathHistoryFilter(it, filter.operation).normalized(history)) }
        }
        if (operations.isNotEmpty()) {
            HistoryFilterRow("Problem type", "history-operation",
                listOf<Pair<Operation?, String>>(null to "All") + operations.map { it to it.label },
                filter.operation) { onFilterChange(filter.copy(operation = it)) }
        }
    }
}

@Composable
private fun <T : Enum<T>> HistoryFilterRow(
    title: String,
    tagPrefix: String,
    options: List<Pair<T?, String>>,
    selected: T?,
    onSelect: (T?) -> Unit
) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        options.forEach { (value, label) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) },
                modifier = Modifier.testTag("$tagPrefix-${value?.name ?: "ALL"}"))
        }
    }
}

@Composable
internal fun MathHistoryGraphs(results: List<PracticeResult>) {
    val points = historyGraphPoints(results)
    val percents = points.map { it.percentCorrect }
    val durations = points.map { it.durationMs }
    val dates = if (points.isEmpty()) "" else {
        val first = formatFinishedDate(points.first().finishedAt)
        val last = formatFinishedDate(points.last().finishedAt)
        if (first == last) first else "$first – $last"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("history-graphs")
        .padding(bottom = 16.dp)) {
        Text("${points.size} ${if (points.size == 1) "result" else "results"} · $dates",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HistoryLineChart("Percentage correct", percents, 100f, { "${it.roundToInt()}%" },
            "Latest ${percentText(percents.last())} · Average ${percentText(percents.average().toFloat())} · " +
                "Best ${percentText(percents.max())}",
            "history-graph-percent")
        val maxSeconds = durations.max() / 1000f
        HistoryLineChart("Time", durations.map { it / 1000f }, niceTimeMaximum(maxSeconds),
            { formatDuration((it * 1000).toLong()) },
            "Latest ${formatDuration(durations.last())} · Average ${formatDuration(durations.average().toLong())} · " +
                "Fastest ${formatDuration(durations.min())}",
            "history-graph-time")
    }
}

private fun percentText(value: Float) = "${value.roundToInt()}%"

/** Rounds the time axis up to a whole 10 seconds below a minute, then to whole minutes. */
internal fun niceTimeMaximum(seconds: Float): Float = when {
    seconds <= 0f -> 10f
    seconds < 60f -> (kotlin.math.ceil(seconds / 10f) * 10f).coerceAtLeast(10f)
    else -> kotlin.math.ceil(seconds / 60f) * 60f
}

internal fun formatFinishedDate(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(zone).format(Instant.ofEpochMilli(epochMillis))

@Composable
private fun HistoryLineChart(
    title: String,
    values: List<Float>,
    maxValue: Float,
    axisLabel: (Float) -> String,
    summary: String,
    tag: String
) {
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val ticks = listOf(0f, maxValue / 2f, maxValue)
    val labels = ticks.map { measurer.measure(axisLabel(it), labelStyle) }
    val axisWidth = with(LocalDensity.current) { labels.maxOf { it.size.width }.toDp() }
    val chartHeight = 172.dp
    val maxZoom = minOf(values.size, MAX_HISTORY_GRAPH_ZOOM).takeHighestOneBit().coerceAtLeast(1)
    var zoom by rememberSaveable(maxZoom) { mutableIntStateOf(1) }
    var initialOffset by remember { mutableIntStateOf(0) }
    val scroll = rememberSaveable(maxZoom, zoom, saver = ScrollState.Saver) { ScrollState(initialOffset) }

    fun changeZoom(nextZoom: Int) {
        val halfWidth = scroll.viewportSize / 2f
        initialOffset = ((scroll.value + halfWidth) * nextZoom / zoom - halfWidth).roundToInt()
            .coerceAtLeast(0)
        zoom = nextZoom
    }

    fun y(value: Float, height: Float): Float {
        val top = labels.last().size.height / 2f
        val bottom = height - labels.first().size.height / 2f
        return bottom - (value / maxValue).coerceIn(0f, 1f) * (bottom - top)
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { changeZoom(zoom / 2) }, enabled = zoom > 1) {
                Icon(Icons.Rounded.Remove, contentDescription = "Zoom out: $title")
            }
            Text("Zoom: ${zoom * 100}%", style = MaterialTheme.typography.labelMedium)
            IconButton(onClick = { changeZoom(zoom * 2) }, enabled = zoom < maxZoom) {
                Icon(Icons.Rounded.Add, contentDescription = "Zoom in: $title")
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Canvas(Modifier.width(axisWidth + 2.dp).height(chartHeight)) {
                ticks.forEachIndexed { index, tick ->
                    val label = labels[index]
                    drawText(label, topLeft = Offset(size.width - 2.dp.toPx() - label.size.width,
                        y(tick, size.height) - label.size.height / 2f))
                }
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val plotWidth = maxWidth
                Canvas(Modifier.testTag(tag).semantics { contentDescription = "$title graph. $summary" }
                    .horizontalScroll(scroll, enabled = zoom > 1)
                    .width(plotWidth * zoom).height(chartHeight)) {
                    val left = 4.dp.toPx()
                    val right = (size.width - 6.dp.toPx()).coerceAtLeast(left)
                    fun x(index: Int) = if (values.size == 1) (left + right) / 2f
                        else left + index * (right - left) / (values.size - 1)
                    ticks.forEach { tick ->
                        val height = y(tick, size.height)
                        drawLine(colors.outlineVariant, Offset(left, height), Offset(right, height), 1.dp.toPx())
                    }
                    if (values.size > 1) {
                        val path = Path().apply {
                            values.forEachIndexed { index, value ->
                                if (index == 0) moveTo(x(index), y(value, size.height))
                                else lineTo(x(index), y(value, size.height))
                            }
                        }
                        drawPath(path, colors.primary,
                            style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    val radius = if ((values.size - 1) / zoom >= 40) 2.dp.toPx() else 4.dp.toPx()
                    values.forEachIndexed { index, value ->
                        drawCircle(colors.primary, radius, Offset(x(index), y(value, size.height)))
                    }
                }
            }
        }
    }
}
