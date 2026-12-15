package com.livesignalmap.mobile.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.livesignalmap.mobile.ui.mapper.NetworkQuality
import com.livesignalmap.mobile.ui.theme.HeatmapColors
import kotlin.math.ceil

private val OverviewSegment = DpSize(2.5.dp, 3.5.dp)
private val OverviewGap = 1.25.dp
private val OverviewDash = DpSize(5.5.dp, 1.5.dp)

internal enum class QualityIndicatorStyle {
    DETAIL, OVERVIEW;

    fun dimensions(quality: NetworkQuality): DpSize = when (this) {
        DETAIL -> DpSize(14.dp, 12.dp)
        OVERVIEW -> if (quality == NetworkQuality.NO_DATA) OverviewDash else DpSize(
            OverviewSegment.width * quality.activeBars + OverviewGap * (quality.activeBars - 1),
            OverviewSegment.height
        )
    }
}

internal const val DetailedMapZoom = 1.5f

internal fun firstQualityIndicatorStyle(zoom: Float): QualityIndicatorStyle =
    if (zoom >= DetailedMapZoom) QualityIndicatorStyle.DETAIL else QualityIndicatorStyle.OVERVIEW

internal fun qualityIndicatorPixelSize(
    density: Density,
    style: QualityIndicatorStyle,
    quality: NetworkQuality
): Size = with(density) {
    val size = style.dimensions(quality)
    Size(ceil(size.width.toPx()), ceil(size.height.toPx()))
}

internal class QualityIndicatorImages(density: Density, colors: HeatmapColors) {
    private val dimensions = NetworkQuality.entries.map { quality ->
        QualityIndicatorStyle.entries.map { qualityIndicatorPixelSize(density, it, quality) }
    }

    fun sizes(quality: NetworkQuality): List<Size> = dimensions[quality.ordinal]

    private val bitmaps = CanvasDrawScope().let { scope ->
        NetworkQuality.entries.map { quality ->
            sizes(quality).mapIndexed { index, size ->
                ImageBitmap(size.width.toInt(), size.height.toInt()).also { bitmap ->
                    scope.draw(density, LayoutDirection.Ltr, Canvas(bitmap), size) {
                        drawQualityIndicator(quality, colors, QualityIndicatorStyle.entries[index])
                    }
                }
            }
        }
    }

    operator fun get(index: Int, quality: NetworkQuality): ImageBitmap = bitmaps[quality.ordinal][index]
}

internal fun DrawScope.drawQualityIndicator(
    quality: NetworkQuality,
    colors: HeatmapColors,
    style: QualityIndicatorStyle
) {
    val activeColor = when (quality) {
        NetworkQuality.HIGH -> colors.high
        NetworkQuality.MEDIUM -> colors.medium
        NetworkQuality.LOW -> colors.low
        NetworkQuality.NO_DATA -> colors.neutral
    }
    val glyph = style.dimensions(quality)
    val width = glyph.width.toPx()
    val height = glyph.height.toPx()
    if (style == QualityIndicatorStyle.OVERVIEW) {
        if (quality == NetworkQuality.NO_DATA) {
            drawRect(activeColor, Offset.Zero, Size(width, height))
        } else {
            val segmentWidth = OverviewSegment.width.toPx()
            val step = segmentWidth + OverviewGap.toPx()
            repeat(quality.activeBars) { index ->
                drawRect(activeColor, Offset(index * step, 0f), Size(segmentWidth, height))
            }
        }
        return
    }
    val barWidth = 3.dp.toPx()
    val gap = 2.5.dp.toPx()
    val outlineWidth = 1.dp.toPx()
    repeat(3) { index ->
        val barHeight = height * (index + 1) / 3
        val point = Offset(index * (barWidth + gap), height - barHeight)
        if (index < quality.activeBars) {
            drawRect(activeColor, point, Size(barWidth, barHeight))
        } else {
            val inset = outlineWidth / 2
            drawRect(
                colors.neutral, point + Offset(inset, inset),
                Size(barWidth - outlineWidth, barHeight - outlineWidth), style = Stroke(outlineWidth)
            )
        }
    }
    if (quality == NetworkQuality.NO_DATA) {
        val inset = outlineWidth
        drawLine(
            colors.neutral, Offset(inset, inset), Offset(width - inset, height - inset),
            strokeWidth = outlineWidth * 1.5f, cap = StrokeCap.Round
        )
    }
}
