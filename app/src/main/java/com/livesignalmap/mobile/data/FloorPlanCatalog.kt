package com.livesignalmap.mobile.data

import com.livesignalmap.mobile.data.model.FloorPlanKey

data class FloorPlanEntry(val key: FloorPlanKey, val assetName: String)

object FloorPlanCatalog {
    val defaultPlan = FloorPlanEntry(FloorPlanKey("str20", 1), "floor_1_android_ready.json")
    val entries = listOf(defaultPlan)
}
