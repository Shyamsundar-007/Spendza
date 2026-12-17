package com.spendza.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** Donut chart; every slice is (value, colour). Sweeps in whenever the data changes. */
@Composable
fun DonutChart(
    slices: List<Pair<Float, Color>>, modifier: Modifier = Modifier, stroke: Dp = 22.dp,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val progress = remember { Animatable(0f) }
    val key = slices.map { it.first to it.second.value }
    LaunchedEffect(key) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(950, easing = FastOutSlowInEasing))
    }
    val track = Sp.c.surfaceAlt
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(stroke / 2)) {
            val sw = stroke.toPx()
            drawArc(track, 0f, 360f, false, style = Stroke(sw))
            val total = slices.sumOf { it.first.toDouble() }.toFloat()
            if (total > 0f) {
                var start = -90f
                val gap = if (slices.size > 1) 2.5f else 0f
                slices.forEach { (v, col) ->
                    val full = v / total * 360f
                    val sweep = full * progress.value
                    drawArc(col, start, max(sweep - gap * progress.value, 0.1f), false, style = Stroke(sw))
                    start += sweep
                }
            }
        }
        content()
    }
}

/** Grouped income/expense bars. The last bar is emphasised. */
@Composable
fun BarPairChart(
    labels: List<String>, income: List<Long>, expense: List<Long>,
    modifier: Modifier = Modifier, height: Dp = 120.dp, highlight: Int = labels.lastIndex,
) {
    val c = Sp.c
    val prog = remember { Animatable(0f) }
    LaunchedEffect(income, expense) {
        prog.snapTo(0f)
        prog.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
    }
    val maxV = (income + expense).maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { i, label ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.fillMaxWidth().height(height)) {
                    val bw = size.width * 0.3f
                    val gap = size.width * 0.06f
                    val x0 = (size.width - (2 * bw + gap)) / 2f
                    val minH = 3.dp.toPx()
                    fun barH(v: Long): Float = if (v <= 0L) 0f else max(size.height * (v.toFloat() / maxV) * prog.value, minH)
                    val a = if (i == highlight) 1f else 0.5f
                    val ih = barH(income[i])
                    val eh = barH(expense[i])
                    val r = CornerRadius(4.dp.toPx())
                    if (ih > 0f) drawRoundRect(c.income.copy(alpha = a), Offset(x0, size.height - ih), Size(bw, ih), r)
                    if (eh > 0f) drawRoundRect(c.expense.copy(alpha = a), Offset(x0 + bw + gap, size.height - eh), Size(bw, eh), r)
                }
                Text(
                    label, style = MaterialTheme.typography.labelSmall,
                    color = if (i == highlight) c.ink else c.inkMuted, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** Smooth line that draws itself in; used for spending trends. */
@Composable
fun LineChart(values: List<Long>, color: Color, modifier: Modifier = Modifier) {
    val prog = remember { Animatable(0f) }
    LaunchedEffect(values) {
        prog.snapTo(0f)
        prog.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
    }
    val grid = Sp.c.border
    Canvas(modifier.fillMaxWidth()) {
        for (i in 0..2) {
            val y = size.height * i / 2f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        if (values.size < 2) return@Canvas
        val maxV = values.max().coerceAtLeast(1L).toFloat()
        val stepX = size.width / (values.size - 1)
        val pad = 6.dp.toPx()
        val pts = values.mapIndexed { i, v -> Offset(i * stepX, size.height - pad - (v / maxV) * (size.height - 2 * pad)) }
        val path = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val cx = (p0.x + p1.x) / 2f
                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }
        }
        val fill = Path().apply {
            addPath(path)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, color.copy(alpha = 0.10f * prog.value))
        val measure = PathMeasure()
        measure.setPath(path, false)
        val partial = Path()
        measure.getSegment(0f, measure.length * prog.value, partial, true)
        drawPath(partial, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Single horizontal bar split into proportional segments. */
@Composable
fun StackedBar(slices: List<Pair<Float, Color>>, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val prog = remember { Animatable(0f) }
    val key = slices.map { it.first }
    LaunchedEffect(key) {
        prog.snapTo(0f)
        prog.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
    }
    val track = Sp.c.surfaceAlt
    Canvas(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2))) {
        drawRect(track)
        val total = slices.sumOf { it.first.toDouble() }.toFloat()
        if (total <= 0f) return@Canvas
        var x = 0f
        val gap = 2.dp.toPx()
        slices.forEach { (v, col) ->
            val w = v / total * size.width * prog.value
            drawRect(col, Offset(x, 0f), Size(max(w - gap, 0f), size.height))
            x += w
        }
    }
}
