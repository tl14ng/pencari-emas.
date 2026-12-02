package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.data.model.Candle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private data class PreparedCandles(
    val items: List<Candle>,
    val minLow: Double,
    val priceRange: Double
)

private data class PreparedEquity(
    val points: List<Double>,
    val minVal: Double,
    val range: Double
)

@Composable
fun XauusdCandlestickChart(
    candles: List<Candle>,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .height(210.dp)
) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val bullColor = MaterialTheme.colorScheme.secondary
    val bearColor = MaterialTheme.colorScheme.error
    val vwapColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.75f)
    val emaFastColor = MaterialTheme.colorScheme.primary
    val emaSlowColor = remember { Color(0xFFFB923C) }

    val prepared = remember(candles) {
        val filtered = ArrayList<Candle>(candles.size)
        var minLow = Double.POSITIVE_INFINITY
        var maxHigh = Double.NEGATIVE_INFINITY
        for (c in candles) {
            if (c.open.isFinite() && c.high.isFinite() && c.low.isFinite() &&
                c.close.isFinite() && c.emaFast.isFinite() && c.emaSlow.isFinite() && c.vwap.isFinite()
            ) {
                filtered.add(c)
                val barMin = min(c.low, min(c.vwap, min(c.emaFast, c.emaSlow)))
                val barMax = max(c.high, max(c.vwap, max(c.emaFast, c.emaSlow)))
                if (barMin < minLow) minLow = barMin
                if (barMax > maxHigh) maxHigh = barMax
            }
        }
        if (filtered.isEmpty()) {
            PreparedCandles(emptyList(), 0.0, 1.0)
        } else {
            PreparedCandles(filtered, minLow, max(0.5, maxHigh - minLow))
        }
    }

    val emaFastPath = remember { Path() }
    val emaSlowPath = remember { Path() }
    val vwapPath = remember { Path() }
    val vwapStroke = remember { Stroke(width = 2.5f) }
    val emaSlowStroke = remember { Stroke(width = 2.8f) }
    val emaFastStroke = remember { Stroke(width = 3.2f) }

    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f || prepared.items.isEmpty()) return@Canvas
        val finiteCandles = prepared.items
        val minLow = prepared.minLow
        val priceRange = prepared.priceRange
        val padY = size.height * 0.08f
        val plotHeight = (size.height - padY * 2f).coerceAtLeast(1f)

        fun yForPrice(price: Double): Float {
            val norm = ((price - minLow) / priceRange).toFloat().coerceIn(0f, 1f)
            return size.height - padY - (norm * plotHeight)
        }

        // Grid lines
        for (g in 0..3) {
            val y = padY + (plotHeight / 3f) * g
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f
            )
        }

        val stepX = size.width / finiteCandles.size.toFloat()
        val bodyWidth = max(3f, stepX * 0.56f)

        emaFastPath.reset()
        emaSlowPath.reset()
        vwapPath.reset()

        for (i in finiteCandles.indices) {
            val candle = finiteCandles[i]
            val centerX = stepX * i + stepX / 2f
            val bull = candle.close >= candle.open
            val color = if (bull) bullColor else bearColor

            // Wick
            drawLine(
                color = color,
                start = Offset(centerX, yForPrice(candle.high)),
                end = Offset(centerX, yForPrice(candle.low)),
                strokeWidth = 2f,
                cap = StrokeCap.Round
            )

            // Body
            val topY = yForPrice(max(candle.open, candle.close))
            val bottomY = yForPrice(min(candle.open, candle.close))
            val rectHeight = max(3f, abs(bottomY - topY))
            drawRect(
                color = color,
                topLeft = Offset(centerX - bodyWidth / 2f, topY),
                size = Size(bodyWidth, rectHeight)
            )

            val yFast = yForPrice(candle.emaFast)
            val ySlow = yForPrice(candle.emaSlow)
            val yVwap = yForPrice(candle.vwap)

            if (i == 0) {
                emaFastPath.moveTo(centerX, yFast)
                emaSlowPath.moveTo(centerX, ySlow)
                vwapPath.moveTo(centerX, yVwap)
            } else {
                emaFastPath.lineTo(centerX, yFast)
                emaSlowPath.lineTo(centerX, ySlow)
                vwapPath.lineTo(centerX, yVwap)
            }
        }

        drawPath(path = vwapPath, color = vwapColor, style = vwapStroke)
        drawPath(path = emaSlowPath, color = emaSlowColor, style = emaSlowStroke)
        drawPath(path = emaFastPath, color = emaFastColor, style = emaFastStroke)
    }
}

@Composable
fun EquityCurveChart(
    points: List<Double>,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .height(160.dp)
) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val prepared = remember(points) {
        val filtered = ArrayList<Double>(points.size)
        var minVal = Double.POSITIVE_INFINITY
        var maxVal = Double.NEGATIVE_INFINITY
        for (p in points) {
            if (p.isFinite()) {
                filtered.add(p)
                if (p < minVal) minVal = p
                if (p > maxVal) maxVal = p
            }
        }
        if (filtered.size < 2) {
            PreparedEquity(emptyList(), 0.0, 1.0)
        } else {
            PreparedEquity(filtered, minVal, max(1.0, maxVal - minVal))
        }
    }

    val strokePath = remember { Path() }
    val fillPath = remember { Path() }
    val lineStroke = remember { Stroke(width = 4f, cap = StrokeCap.Round) }
    val fillBrush = remember(lineColor) {
        Brush.verticalGradient(colors = listOf(lineColor.copy(alpha = 0.32f), Color.Transparent))
    }

    Canvas(modifier = modifier) {
        val finitePoints = prepared.points
        if (size.width <= 0f || size.height <= 0f || finitePoints.size < 2) return@Canvas
        val minVal = prepared.minVal
        val range = prepared.range
        val padY = size.height * 0.10f
        val plotHeight = (size.height - padY * 2f).coerceAtLeast(1f)

        for (g in 0..2) {
            val y = padY + (plotHeight / 2f) * g
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }

        strokePath.reset()
        fillPath.reset()
        val stepX = size.width / (finitePoints.size - 1).toFloat()

        for (idx in finitePoints.indices) {
            val value = finitePoints[idx]
            val x = idx * stepX
            val norm = ((value - minVal) / range).toFloat().coerceIn(0f, 1f)
            val y = size.height - padY - norm * plotHeight
            if (idx == 0) {
                strokePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                strokePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == finitePoints.lastIndex) {
                fillPath.lineTo(x, size.height)
                fillPath.close()
            }
        }

        drawPath(path = fillPath, brush = fillBrush)
        drawPath(path = strokePath, color = lineColor, style = lineStroke)
    }
}
