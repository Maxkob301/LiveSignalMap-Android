package com.livesignalmap.mobile.data

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.livesignalmap.mobile.data.model.FloorCoordinates
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.data.model.FloorRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.math.BigDecimal
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

internal data class FloorPlanDiagnostic(val file: String, val regionId: String?, val reason: String) {
    override fun toString(): String = "$file [${regionId ?: "plan"}]: $reason"
}

internal data class FloorPlanLoadResult(
    val plans: Map<FloorPlanKey, FloorPlan>,
    val errors: List<FloorPlanDiagnostic>,
    val compatibilityWarnings: List<FloorPlanDiagnostic>
)

object FloorMapLoader {
    private const val MAX_DECIMAL_PRECISION = 128
    private const val MAX_DECIMAL_SCALE = 128
    private val buildingKeyPattern = Regex("[a-z][a-z0-9]*(-[a-z0-9]+)*")
    private val regionSuffixPattern = Regex("[a-z0-9]+(-[a-z0-9]+)*")
    private val regionTypes = setOf("room", "corridor", "service", "unknown")
    private val json = Gson().getAdapter(JsonElement::class.java)

    internal suspend fun loadCatalog(context: Context): FloorPlanLoadResult =
        loadCatalog(FloorPlanCatalog.entries) { file ->
            context.assets.open(file).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

    internal suspend fun loadCatalog(
        entries: List<FloorPlanEntry>,
        readAsset: (String) -> String
    ): FloorPlanLoadResult = withContext(Dispatchers.Default) {
        val errors = mutableListOf<FloorPlanDiagnostic>()
        val warnings = mutableListOf<FloorPlanDiagnostic>()
        val parsed = mutableListOf<Pair<FloorPlanEntry, FloorPlan>>()
        val entriesByKey = entries.groupBy { it.key }
        for (entry in entries) {
            if (entriesByKey.getValue(entry.key).size > 1) {
                errors += FloorPlanDiagnostic(entry.assetName, null, "Duplicate plan key ${entry.key}")
                continue
            }
            val source = try {
                withContext(Dispatchers.IO) { readAsset(entry.assetName) }
            } catch (e: IOException) {
                errors += FloorPlanDiagnostic(entry.assetName, null, "Cannot read file: ${e.message}")
                continue
            }
            try {
                parsed += entry to parse(entry, source, warnings)
            } catch (e: InvalidPlan) {
                errors += FloorPlanDiagnostic(entry.assetName, e.regionId, e.message.orEmpty())
            }
        }
        val filesByRegion = parsed.flatMap { (entry, plan) -> plan.regions.map { it.id to entry.assetName } }
            .groupBy({ it.first }, { it.second })
        val conflictingFiles = mutableSetOf<String>()
        for ((regionId, files) in filesByRegion) {
            if (files.size < 2) continue
            conflictingFiles += files
            for (file in files) {
                errors += FloorPlanDiagnostic(file, regionId, "Region ID also occurs in ${files.filter { it != file }.joinToString()}")
            }
        }
        FloorPlanLoadResult(
            plans = parsed.filterNot { it.first.assetName in conflictingFiles }
                .associate { (entry, plan) -> entry.key to plan },
            errors = errors,
            compatibilityWarnings = warnings
        )
    }

    private fun parse(
        entry: FloorPlanEntry,
        source: String,
        warnings: MutableList<FloorPlanDiagnostic>
    ): FloorPlan {
        val root = try {
            JsonReader(source.reader()).use { reader ->
                val value = json.read(reader)
                requirePlan(reader.peek() == JsonToken.END_DOCUMENT, "Unexpected content after JSON")
                value.objectValue("plan")
            }
        } catch (e: IOException) {
            throw InvalidPlan(null, "Invalid JSON: ${e.message}")
        }
        val version = root.int("schemaVersion")
        val legacy = when (version) {
            1 -> {
                requirePlan(entry == FloorPlanCatalog.defaultPlan && root.string("floor") == "ground",
                    "v1 is reserved for the existing first-floor asset")
                true
            }
            2 -> {
                val buildingKey = root.string("buildingKey")
                val floor = root.int("floor")
                requirePlan(buildingKeyPattern.matches(buildingKey) && FloorPlanKey(buildingKey, floor) == entry.key,
                    "buildingKey and floor must match the catalog")
                requirePlan(entry.assetName == "floor_${buildingKey}_$floor.json", "File name must match buildingKey and floor")
                false
            }
            else -> throw InvalidPlan(null, "Unsupported schemaVersion $version")
        }
        val meta = root.get("coordinateSystem").objectValue("coordinateSystem")
        val sourceWidth = meta.get("width").decimal("width")
        val sourceHeight = meta.get("height").decimal("height")
        val width = sourceWidth.toFloat()
        val height = sourceHeight.toFloat()
        requirePlan(width.isFinite() && height.isFinite() && width > 0 && height > 0, "Invalid coordinateSystem dimensions")
        val units = meta.string("units")
        val origin = meta.string("origin")
        requirePlan(units in setOf("pdf_points", "px") && origin == "top-left", "Unsupported coordinateSystem units or origin")
        val coordinates = FloorCoordinates(width, height, units, origin)
        val roomArray = root.get("rooms")
        requirePlan(roomArray?.isJsonArray == true && roomArray.asJsonArray.size() > 0, "rooms must be a non-empty array")
        val ids = mutableSetOf<String>()
        val sources = roomArray.asJsonArray.mapIndexed { index, value ->
            val room = value.objectValue("rooms[$index]")
            val id = room.string("id")
            try {
                requirePlan(id.isNotBlank() && id.length <= 100, "Invalid region ID")
                requirePlan(ids.add(id), "Duplicate region ID")
                if (!legacy) {
                    val prefix = "${entry.key.buildingKey}-f${entry.key.floor}-"
                    requirePlan(id.startsWith(prefix) && regionSuffixPattern.matches(id.removePrefix(prefix)),
                        "Region ID must begin with $prefix and end with a stable key")
                }
                val type = room.string("type")
                requirePlan(type in regionTypes, "Unsupported region type $type")
                val verified = room.get("verified")
                requirePlan(verified?.isJsonPrimitive == true && verified.asJsonPrimitive.isBoolean, "verified must be boolean")
                val number = room.get("number")
                val label = when {
                    number == null || number.isJsonNull -> null
                    else -> room.string("number").takeIf { it.isNotBlank() && (!legacy || it != "null") }
                }
                if (!legacy) {
                    requirePlan(number == null || number.isJsonNull || label != null, "number must be non-blank or null")
                    requirePlan(type != "unknown" || (!verified.asBoolean && label == null),
                        "unknown regions must be unverified and have no number")
                }
                val polygon = room.get("polygon")
                requirePlan(polygon?.isJsonArray == true, "polygon must be an array")
                RegionSource(id, label, type, verified.asBoolean, polygon.asJsonArray.mapIndexed { i, point ->
                    point.point("polygon[$i]", sourceWidth, sourceHeight)
                }, room.get("labelPosition").point("labelPosition", sourceWidth, sourceHeight))
            } catch (e: InvalidPlan) {
                throw InvalidPlan(id, e.message.orEmpty())
            }
        }
        validateGeometry(entry, sources, legacy, warnings)
        val regions = sources.map { it.toFloorRegion() }
        val bounds = if (legacy) FloorGeometry.bounds(regions) else Rect(0f, 0f, width, height)
        requirePlan(bounds.width > 0 && bounds.height > 0, "Empty display bounds")
        return FloorPlan(entry.key, coordinates, bounds, regions)
    }

    private fun validateGeometry(
        entry: FloorPlanEntry,
        regions: List<RegionSource>,
        legacy: Boolean,
        warnings: MutableList<FloorPlanDiagnostic>
    ) {
        fun report(id: String, reason: String) {
            if (!legacy) throw InvalidPlan(id, reason)
            warnings += FloorPlanDiagnostic(entry.assetName, id, reason)
        }

        val simpleRegions = regions.mapNotNull { region ->
            val distinct = region.vertices.toSet().size
            requirePlan(distinct >= 3, "Polygon must have at least three distinct vertices", region.id)
            if (distinct != region.vertices.size) report(region.id, "Polygon repeats a vertex")
            val polygon = ExactFloorPolygon(region.vertices)
            val area = polygon.hasArea()
            if (!area) report(region.id, "Polygon has zero area")
            val intersects = polygon.selfIntersects()
            if (intersects) report(region.id, "Polygon has a self-intersection or overlapping edges")
            if (!polygon.strictlyContains(region.labelPosition)) {
                report(region.id, "Label position must be strictly inside the polygon")
            }
            if (area && !intersects) region.id to polygon else null
        }
        for ((index, region) in simpleRegions.withIndex()) {
            val (id, polygon) = region
            for (j in 0 until index) {
                val (otherId, otherPolygon) = simpleRegions[j]
                if (polygon.interiorsOverlap(otherPolygon)) {
                    report(id, "Polygon interior overlaps $otherId")
                }
            }
        }
    }

    private data class RegionSource(
        val id: String,
        val number: String?,
        val type: String,
        val verified: Boolean,
        val vertices: List<ExactFloorPoint>,
        val labelPosition: ExactFloorPoint
    ) {
        fun toFloorRegion(): FloorRegion {
            val polygon = vertices.map { it.toOffset() }
            val label = labelPosition.toOffset()
            // Widening a Float to Double is exact. BigDecimal(Double) then captures the
            // actual binary coordinate available to Canvas, not its shortest printed form.
            val renderedVertices = polygon.map { it.toExactPoint() }
            requirePlan(renderedVertices.toSet().size == vertices.toSet().size,
                "Polygon vertices collapse at Float rendering precision", id)
            val rendered = ExactFloorPolygon(renderedVertices)
            requirePlan(rendered.hasArea() && !rendered.selfIntersects(),
                "Polygon degenerates or self-intersects at Float rendering precision", id)
            requirePlan(rendered.strictlyContains(label.toExactPoint()),
                "Label leaves the polygon interior at Float rendering precision", id)
            return FloorRegion(id, number, polygon, label, type, verified)
        }

        private fun ExactFloorPoint.toOffset() = Offset(x.toFloat(), y.toFloat())

        private fun Offset.toExactPoint() = ExactFloorPoint(BigDecimal(x.toDouble()), BigDecimal(y.toDouble()))
    }

    private fun JsonElement?.point(name: String, width: BigDecimal, height: BigDecimal): ExactFloorPoint {
        requirePlan(this?.isJsonArray == true && asJsonArray.size() == 2, "$name must be an [x, y] pair")
        val x = asJsonArray[0].decimal("$name.x")
        val y = asJsonArray[1].decimal("$name.y")
        requirePlan(x.signum() >= 0 && x <= width && y.signum() >= 0 && y <= height, "$name is outside the coordinate system")
        return ExactFloorPoint(x, y)
    }

    private fun JsonElement?.objectValue(name: String): JsonObject {
        requirePlan(this?.isJsonObject == true, "$name must be an object")
        return asJsonObject
    }

    private fun JsonObject.string(name: String): String {
        val value = get(name)
        requirePlan(value?.isJsonPrimitive == true && value.asJsonPrimitive.isString, "$name must be a string")
        return value.asString
    }

    private fun JsonObject.int(name: String): Int {
        val value = get(name)
        requirePlan(value?.isJsonPrimitive == true && value.asJsonPrimitive.isNumber, "$name must be an integer")
        return value.asString.toIntOrNull() ?: throw InvalidPlan(null, "$name must be an integer")
    }

    private fun JsonElement?.decimal(name: String): BigDecimal {
        requirePlan(this?.isJsonPrimitive == true && asJsonPrimitive.isNumber, "$name must be a number")
        val token = asString
        requirePlan(token.length <= 2 * MAX_DECIMAL_PRECISION, "$name exceeds supported decimal precision")
        val value = token.toBigDecimalOrNull() ?: throw InvalidPlan(null, "$name must be a finite decimal")
        requirePlan(value.scale() in -MAX_DECIMAL_SCALE..MAX_DECIMAL_SCALE &&
            value.precision() <= MAX_DECIMAL_PRECISION, "$name must be finite at rendering precision and within supported decimal precision")
        // Normalization is exact and makes point equality independent of trailing zeros.
        return value.stripTrailingZeros()
    }

    @OptIn(ExperimentalContracts::class)
    private fun requirePlan(valid: Boolean, reason: String, regionId: String? = null) {
        contract { returns() implies valid }
        if (!valid) throw InvalidPlan(regionId, reason)
    }

    private class InvalidPlan(val regionId: String?, reason: String) : IllegalArgumentException(reason)
}
