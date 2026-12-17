package com.livesignalmap.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorRegion
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import android.graphics.Paint
import com.livesignalmap.mobile.ui.theme.LocalSignalColors

private val OffsetSaver = listSaver<Offset, Float>(
    save = { offset ->
        listOf(offset.x, offset.y)
    },
    restore = { values ->
        Offset(
            x = values[0],
            y = values[1]
        )
    }
)

internal val FloorPlanZoom = SemanticsPropertyKey<Float>("FloorPlanZoom")

@Composable
internal fun InteractiveFloorPlan(
    plan: FloorPlan,
    modifier: Modifier = Modifier,
    selectedRegionId: String? = null,
    bottomOcclusionPx: Int = 0,
    qualityMarkers: List<FloorQualityMarker> = emptyList(),
    unmonitoredRegionIds: Set<String> = emptySet(),
    onRegionSelected: (FloorRegion?) -> Unit = {}
) = key(plan.key.buildingKey, plan.key.floor) {
    val currentOnRegionSelected by rememberUpdatedState(onRegionSelected)
    val bounds = plan.displayBounds
    val regions = plan.regions
    var zoom by rememberSaveable {
        mutableFloatStateOf(1f)
    }

    var pan by rememberSaveable(
        stateSaver = OffsetSaver
    ) {
        mutableStateOf(Offset.Zero)
    }
    val density = LocalDensity.current
    val paddingPx = with(density) { 24.dp.toPx() }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(selectedRegionId, bottomOcclusionPx, viewportSize, paddingPx) {
        if (bottomOcclusionPx == 0) return@LaunchedEffect
        val point = regions.firstOrNull { it.id == selectedRegionId }?.labelPosition ?: return@LaunchedEffect
        val viewport = Size(viewportSize.width.toFloat(), viewportSize.height.toFloat())
        val transform = FloorPlanTransform.fit(bounds, viewport, paddingPx) ?: return@LaunchedEffect
        pan = transform.revealAboveCard(point, zoom, pan, bottomOcclusionPx.toFloat(), paddingPx)
    }

    val colors = MaterialTheme.colorScheme
    val heatmap = LocalSignalColors.current.heatmap
    val unmonitored = LocalSignalColors.current.unmonitoredRegion
    val selectedUnmonitoredFill = colors.primary.copy(alpha = 0.18f).compositeOver(unmonitored.fill)
    val indicatorImages = remember(density.density, heatmap) { QualityIndicatorImages(density, heatmap) }
    val drawings = remember(plan, colors) {
        regions.filter { it.polygon.size >= 3 }.map { region ->
            val polygon = region.polygon
            val path = Path().apply {
                moveTo(polygon.first().x, polygon.first().y)
                for (index in 1 until polygon.size) lineTo(polygon[index].x, polygon[index].y)
                close()
            }
            val rect = Rect(polygon.minOf { it.x }, polygon.minOf { it.y }, polygon.maxOf { it.x }, polygon.maxOf { it.y })
            val neutral = when (region.type) {
                "room" -> colors.surfaceBright
                "corridor" -> colors.surface
                "service" -> colors.surfaceDim
                else -> colors.surfaceVariant.copy(alpha = 0.35f).compositeOver(colors.surface)
            }
            RegionDrawing(region, path, rect, neutral, colors.primary.copy(alpha = 0.18f).compositeOver(neutral))
        }
    }
    val occupied = remember(drawings.size, qualityMarkers.size) {
        DrawingBounds(drawings.size + qualityMarkers.size)
    }
    val labelPaint = remember(colors.onSurface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.onSurface.toArgb()
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.DEFAULT,
                android.graphics.Typeface.BOLD
            )
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics { this[FloorPlanZoom] = zoom }
            .onSizeChanged { viewportSize = it }
            .pointerInput(plan.key, bounds, paddingPx, bottomOcclusionPx) {
                detectTransformGestures { centroid, panChange, zoomChange, _ ->
                    val viewport = Size(size.width.toFloat(), size.height.toFloat())
                    val transform = FloorPlanTransform.fit(bounds, viewport, paddingPx)
                    val newZoom = (zoom * zoomChange).coerceIn(1f, 8f)
                    if (transform != null) {
                        pan = transform.panAfterGesture(centroid, panChange, pan, zoom, newZoom, bottomOcclusionPx.toFloat())
                    }
                    zoom = newZoom
                }
            }
            .pointerInput(plan, paddingPx) {
                detectTapGestures { tapPosition ->
                    val viewport = Size(size.width.toFloat(), size.height.toFloat())
                    val transform = FloorPlanTransform.fit(bounds, viewport, paddingPx) ?: return@detectTapGestures
                    currentOnRegionSelected(transform.hitTest(plan, tapPosition, zoom, pan))
                }
            }
    ) {
        val transform = FloorPlanTransform.fit(bounds, size, paddingPx) ?: return@Canvas
        val scale = transform.horizontalLength(1f, zoom)
        val origin = transform.toScreen(Offset.Zero, zoom, pan)
        val regularStroke = Stroke(1.5.dp.toPx() / scale)
        val selectedStroke = Stroke(3.dp.toPx() / scale)
        val strokeMargin = Offset(2.dp.toPx(), 2.dp.toPx())
        val visible = Rect(
            transform.toPlan(-strokeMargin, zoom, pan),
            transform.toPlan(Offset(size.width, size.height) + strokeMargin, zoom, pan)
        )
        withTransform({
            translate(origin.x, origin.y)
            scale(scale, scale, Offset.Zero)
        }) {
            for ((region, path, bounds, neutral, selectedFill) in drawings) {
                if (!visible.overlaps(bounds)) continue
                val selected = region.id == selectedRegionId
                val outsideMonitoring = region.id in unmonitoredRegionIds
                val fill = if (outsideMonitoring) {
                    if (selected) selectedUnmonitoredFill else unmonitored.fill
                } else {
                    if (selected) selectedFill else neutral
                }
                val outline = when {
                    selected -> colors.primary
                    outsideMonitoring -> unmonitored.outline
                    else -> colors.outline
                }
                drawPath(path, fill)
                drawPath(path, outline, style = if (selected) selectedStroke else regularStroke)
            }
        }
        occupied.clear()
        val firstStyle = firstQualityIndicatorStyle(zoom)
        val showLabels = firstStyle == QualityIndicatorStyle.DETAIL
        val preferredFontSize = (13f * zoom).coerceIn(13f, 36f)
        labelPaint.textSize = preferredFontSize
        val preferredHalfHeight = (labelPaint.descent() - labelPaint.ascent()) / 2f
        if (showLabels) {
            val canvas = drawContext.canvas.nativeCanvas
            for ((region, _, bounds) in drawings) {
                val number = region.number ?: continue
                val screenPosition = transform.toScreen(region.labelPosition, zoom, pan)
                val availableWidth = bounds.width * scale * 0.8f
                if (screenPosition.x < -availableWidth / 2 || screenPosition.x > size.width + availableWidth / 2 ||
                    screenPosition.y < -preferredHalfHeight || screenPosition.y > size.height + preferredHalfHeight
                ) continue
                labelPaint.textSize = preferredFontSize
                val textWidth = labelPaint.measureText(number)
                if (textWidth > availableWidth && textWidth > 0f) {
                    labelPaint.textSize = preferredFontSize * (availableWidth / textWidth)
                }
                val halfWidth = minOf(textWidth, availableWidth) / 2f
                val halfHeight = (labelPaint.descent() - labelPaint.ascent()) / 2f
                val left = screenPosition.x - halfWidth
                val right = screenPosition.x + halfWidth
                val top = screenPosition.y - halfHeight
                val bottom = screenPosition.y + halfHeight
                if (right < 0f || left > size.width || bottom < 0f || top > size.height) continue
                occupied.add(left, top, right, bottom)
                canvas.drawText(
                    number, screenPosition.x, screenPosition.y - (labelPaint.ascent() + labelPaint.descent()) / 2f,
                    labelPaint
                )
            }
        }

        val margin = 1.5.dp.toPx()
        val labelGap = 2.dp.toPx()
        val markerViewport = Size(size.width, size.height - bottomOcclusionPx)
        for ((anchor, quality) in qualityMarkers) {
            val screen = transform.toScreen(anchor.position, zoom, pan)
            val labelOffset = if (showLabels && anchor.region.number != null) {
                preferredHalfHeight + labelGap
            } else null
            val sizes = indicatorImages.sizes(quality)
            val index = selectQualityIndicatorSize(
                anchor, screen, scale, labelOffset, markerViewport, margin, sizes, occupied, firstStyle.ordinal
            )
            if (index < 0) continue
            val markerSize = sizes[index]
            val position = qualityIndicatorTopLeft(screen, markerSize, labelOffset)
            drawImage(indicatorImages[index, quality], position)
            occupied.add(position.x, position.y, position.x + markerSize.width, position.y + markerSize.height)
        }
    }
}

private data class RegionDrawing(
    val region: FloorRegion,
    val path: Path,
    val bounds: Rect,
    val neutral: Color,
    val selectedFill: Color
)
