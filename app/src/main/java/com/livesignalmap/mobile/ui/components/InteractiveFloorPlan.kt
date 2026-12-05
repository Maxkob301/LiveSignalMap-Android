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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorRegion
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import android.graphics.Paint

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
@Composable
internal fun InteractiveFloorPlan(
    plan: FloorPlan,
    modifier: Modifier = Modifier,
    selectedRegionId: String? = null,
    bottomOcclusionPx: Int = 0,
    regionColors: Map<String, Color> = emptyMap(),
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
        regions.forEach { region ->
            if (region.polygon.size < 3) return@forEach

            val path = Path().apply {
                val first = transform.toScreen(region.polygon.first(), zoom, pan)
                moveTo(first.x, first.y)

                region.polygon.drop(1).forEach { point ->
                    val transformed = transform.toScreen(point, zoom, pan)
                    lineTo(transformed.x, transformed.y)
                }

                close()
            }

            val isSelected = region.id == selectedRegionId


            val heatmapColor = regionColors[region.id]

            val fillColor = when {
                isSelected -> colors.primary.copy(alpha = 0.32f)
                heatmapColor != null -> heatmapColor.copy(alpha = 0.55f)
                else -> colors.primary.copy(alpha = 0.11f)
            }

            drawPath(
                path = path,
                color = fillColor
            )


            drawPath(
                path = path,
                color = if (isSelected) {
                    colors.primary
                } else {
                    colors.outline
                },
                style = Stroke(
                    width = if (isSelected) 3.dp.toPx() else 1.5.dp.toPx()
                )
            )

        }
        if (zoom >= 1.5f) {
            drawContext.canvas.nativeCanvas.apply {
                regions.forEach { region ->
                    val number = region.number ?: return@forEach

                    val screenPosition = transform.toScreen(region.labelPosition, zoom, pan)

                    val minX = region.polygon.minOf { it.x }
                    val maxX = region.polygon.maxOf { it.x }


                    val roomWidth = transform.horizontalLength(maxX - minX, zoom)


                    val availableWidth = roomWidth * 0.8f


                    val preferredFontSize = (13f * zoom).coerceIn(13f, 36f)

                    labelPaint.textSize = preferredFontSize


                    val textWidth = labelPaint.measureText(number)


                    val fontSize = if (textWidth > availableWidth && textWidth > 0f) {
                        preferredFontSize * (availableWidth / textWidth)
                    } else {
                        preferredFontSize
                    }

                    labelPaint.textSize = fontSize

                    drawText(
                        number,
                        screenPosition.x,
                        screenPosition.y -
                                (labelPaint.ascent() + labelPaint.descent()) / 2f,
                        labelPaint
                    )
                }
            }
        }
    }
}
