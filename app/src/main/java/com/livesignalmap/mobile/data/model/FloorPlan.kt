package com.livesignalmap.mobile.data.model

import androidx.compose.ui.geometry.Rect

data class FloorPlanKey(val buildingKey: String, val floor: Int)

data class FloorCoordinates(val width: Float, val height: Float, val units: String, val origin: String)

data class FloorPlan(
    val key: FloorPlanKey,
    val coordinates: FloorCoordinates,
    val displayBounds: Rect,
    val regions: List<FloorRegion>
)
