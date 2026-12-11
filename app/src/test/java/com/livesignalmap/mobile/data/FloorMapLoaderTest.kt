package com.livesignalmap.mobile.data

import androidx.compose.ui.geometry.Rect
import com.livesignalmap.mobile.data.model.FloorPlanKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class FloorMapLoaderTest {
    private val second = FloorPlanEntry(FloorPlanKey("str20", 2), "floor_str20_2.json")
    private val third = FloorPlanEntry(FloorPlanKey("str20", 3), "floor_str20_3.json")

    @Test
    fun productionCatalogPreservesFirstFloorIdsAndLegacyFraming() = runBlocking {
        val result = FloorMapLoader.loadCatalog(FloorPlanCatalog.entries) { name ->
            File("src/main/assets", name).readText()
        }
        assertTrue(result.errors.joinToString("\n"), result.errors.isEmpty())
        assertEquals(FloorPlanCatalog.entries.map { it.key }.toSet(), result.plans.keys)
        val first = result.plans.getValue(FloorPlanCatalog.defaultPlan.key)
        assertEquals(2448f, first.coordinates.width, 0f)
        assertEquals(1584f, first.coordinates.height, 0f)
        assertEquals("pdf_points", first.coordinates.units)
        assertEquals(Rect(756.52f, 459.36f, 1668.82f, 1270.03f), first.displayBounds)
        assertEquals(153, first.regions.size)
        val ids = first.regions.joinToString("\n") { it.id }
        val hash = MessageDigest.getInstance("SHA-256").digest(ids.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals("e09db556a5526d4dbeb448fe09c5a302b6c7759f6ad62f9181ee0c6f6afbbb7f", hash)
        assertEquals(72, result.compatibilityWarnings.size)
        assertTrue(result.compatibilityWarnings.all { it.reason.startsWith("Polygon interior overlaps") })
        result.compatibilityWarnings.forEach(::println)
    }

    @Test
    fun productionCatalogLoadsAllConfirmedRegionsWithoutChangingTheirLabels() = runBlocking {
        val result = FloorMapLoader.loadCatalog(FloorPlanCatalog.entries) { name ->
            File("src/main/assets", name).readText()
        }
        assertTrue(result.errors.joinToString(), result.errors.isEmpty())
        val plans = (2..4).map { floor -> result.plans.getValue(FloorPlanKey("str20", floor)) }
        assertEquals(listOf(149, 150, 83), plans.map { it.regions.size })
        val regions = plans.flatMap { it.regions }
        assertTrue(regions.all { it.verified })
        assertEquals(mapOf("room" to 319, "corridor" to 28, "service" to 35), regions.groupingBy { it.type }.eachCount())
        assertTrue(regions.filter { it.type != "room" }.all { it.number == null })
        val grouped = plans.flatMap { plan ->
            plan.regions.filter { it.type == "room" && it.number != null }.groupBy { it.number }.values
        }
        assertEquals(254, grouped.size)
        assertEquals(35, grouped.count { it.size > 1 })
        assertEquals(66, regions.count { it.number == null })
        assertEquals(
            mapOf("220, 220а" to 1, "№6" to 3, "336.1" to 1, "06а" to 1, "Зал актовый" to 1),
            regions.filter { it.number in setOf("220, 220а", "№6", "336.1", "06а", "Зал актовый") }
                .groupingBy { it.number }.eachCount()
        )
    }

    @Test
    fun v2LoadsDifferentPlanExtentsAndAllowsRepeatedLabelsAndSharedEdges() = runBlocking {
        val result = load(
            second to plan(second, rooms = listOf(
                room("str20-f2-a"),
                room("str20-f2-b", "[[10,0],[20,0],[20,10],[10,10]]", "[15,5]")
            ).joinToString()),
            third to plan(third, width = "30", height = "80")
        )
        assertTrue(result.errors.joinToString(), result.errors.isEmpty())
        assertEquals(Rect(0f, 0f, 100f, 40f), result.plans.getValue(second.key).displayBounds)
        assertEquals(Rect(0f, 0f, 30f, 80f), result.plans.getValue(third.key).displayBounds)
        assertEquals(listOf("007", "007"), result.plans.getValue(second.key).regions.map { it.number })
    }

    @Test
    fun rejectsDuplicateIdsWithinFileAndAcrossCatalog() = runBlocking {
        val dual = room("str20-f2-a")
        val within = load(second to plan(second, rooms = "$dual,$dual"))
        assertEquals("str20-f2-a", within.errors.single().regionId)
        assertTrue(within.errors.single().reason.contains("Duplicate"))

        val annex = FloorPlanEntry(FloorPlanKey("str20-f2", 3), "floor_str20-f2_3.json")
        val repeatedId = "str20-f2-f3-a"
        val across = load(
            second to plan(second, rooms = room(repeatedId)),
            annex to plan(annex, rooms = room(repeatedId)),
            third to plan(third)
        )
        assertEquals(setOf(third.key), across.plans.keys)
        assertEquals(setOf(second.assetName, annex.assetName), across.errors.map { it.file }.toSet())
        assertTrue(across.errors.all { it.regionId == repeatedId && it.reason.contains("also occurs") })
    }

    @Test
    fun reportsInvalidVersionReadAndMetadataWhileLoadingOtherEntry() = runBlocking {
        val sources = mapOf(second.assetName to plan(second).replace("\"schemaVersion\":2", "\"schemaVersion\":99"))
        val result = FloorMapLoader.loadCatalog(listOf(second, third)) { file ->
            sources[file] ?: throw IOException("asset missing")
        }
        assertTrue(result.plans.isEmpty())
        assertTrue(result.errors[0].reason.contains("Unsupported schemaVersion 99"))
        assertTrue(result.errors[1].reason.contains("asset missing"))
        val mismatch = load(second to plan(third), third to plan(third))
        assertEquals(setOf(third.key), mismatch.plans.keys)
        assertTrue(mismatch.errors.single().reason.contains("must match the catalog"))
        val malformed = load(second to "{\"schemaVersion\":2,")
        assertTrue(malformed.errors.single().reason.contains("Invalid JSON"))
    }

    @Test
    fun rejectsInvalidRegionsWithFileIdAndReason() = runBlocking {
        val id = "str20-f2-a"
        val cases = listOf(
            room(id, "[[0,0],[10,0]]") to "three distinct",
            room(id, "[[0,0],[5,0],[10,0]]") to "zero area",
            room(id, "[[0,0],[10,10],[0,9],[7,0]]") to "self-intersection",
            room(id, "[[0,0],[10,0],[10,10],[0,10],[0,0]]") to "repeats a vertex",
            room(id, label = "[10,5]") to "strictly inside",
            room(id, label = "[101,5]") to "outside the coordinate system",
            room(id, label = "[1e900,5]") to "finite",
            room(id).replace("\"room\"", "\"office\"") to "Unsupported region type",
            room(id).replace(",\"verified\":true", "") to "verified must be boolean",
            room(id).replace("\"room\"", "\"unknown\"") to "unknown regions"
        )
        for ((region, expected) in cases) {
            val error = load(second to plan(second, rooms = region)).errors.single()
            assertEquals(second.assetName, error.file)
            assertEquals(id, error.regionId)
            assertTrue(error.toString(), error.reason.contains(expected))
        }
    }

    @Test
    fun distinguishesInteriorOverlapFromBoundaryContact() = runBlocking {
        val first = room("str20-f2-a")
        val adjoining = room("str20-f2-b", "[[10,10],[20,10],[20,20],[10,20]]", "[15,15]")
        val inside = room("str20-f2-b", "[[2,2],[8,2],[8,8],[2,8]]")
        val crossing = room("str20-f2-b", "[[8,1],[12,1],[12,9],[8,9]]", "[11,5]")
        val same = room("str20-f2-b")
        assertTrue(load(second to plan(second, rooms = "$first,$adjoining")).errors.isEmpty())
        val diagonalA = room("str20-f2-a", "[[0,0],[10,10],[0,10]]", "[1,5]")
        val diagonalB = room("str20-f2-b", "[[10,10],[0,0],[10,0]]", "[7,2]")
        assertTrue(load(second to plan(second, rooms = "$diagonalA,$diagonalB")).errors.isEmpty())
        for (region in listOf(inside, crossing, same)) {
            val error = load(second to plan(second, rooms = "$first,$region")).errors.single()
            assertEquals("str20-f2-b", error.regionId)
            assertTrue(error.reason.contains("overlaps str20-f2-a"))
        }
    }

    @Test
    fun acceptsPartialSharedDiagonalBoundaryRepresentableInDecimal() = runBlocking {
        val lower = room("str20-f2-a", "[[0,0],[3,0],[3,0.3]]", "[2,0.05]")
        val upper = room("str20-f2-b", "[[1.000,0.1000],[2,0.20],[1,1]]", "[1.25,0.3]")
        val result = load(second to plan(second, rooms = "$lower,$upper"))
        assertTrue(result.errors.joinToString(), result.errors.isEmpty())
    }

    @Test
    fun acceptsSharedHorizontalAndPartialVerticalEdgesWithOppositeWinding() = runBlocking {
        val base = room("str20-f2-a")
        val above = room("str20-f2-b", "[[0,10.000],[0,20],[10,20],[10,10]]", "[5,15]")
        val side = room("str20-f2-c", "[[10.0,2],[10,8],[20,8],[20,2]]", "[15,5]")
        val result = load(second to plan(second, rooms = "$base,$above,$side"))
        assertTrue(result.errors.joinToString(), result.errors.isEmpty())
    }

    @Test
    fun rejectsOverlapEvenWhenItsWidthDisappearsAtRenderingPrecision() = runBlocking {
        val first = room("str20-f2-a")
        val secondRoom = room("str20-f2-b",
            "[[9.99999999999999999999999999,0],[20,0],[20,10],[9.99999999999999999999999999,10]]", "[15,5]")
        val error = load(second to plan(second, rooms = "$first,$secondRoom")).errors.single()
        assertEquals("str20-f2-b", error.regionId)
        assertTrue(error.toString(), error.reason.contains("overlaps str20-f2-a"))
    }

    @Test
    fun rejectsReversedCoincidentPolygons() = runBlocking {
        val first = room("str20-f2-a")
        val same = room("str20-f2-b", "[[10.00,10],[10,0],[0,0],[0,10]]")
        val error = load(second to plan(second, rooms = "$first,$same")).errors.single()
        assertTrue(error.toString(), error.reason.contains("overlaps str20-f2-a"))
    }

    @Test
    fun rejectsPolygonsThatLoseRenderableGeometryAfterExactValidation() = runBlocking {
        val collapsedVertices = room("str20-f2-a",
            "[[100,0],[100.0000001,0],[100.0000001,10],[100,10]]", "[100.00000005,5]")
        val noRenderedArea = room("str20-f2-a",
            "[[0,0],[1,1],[2,2.00000000001]]", "[1.5,1.500000000006]")
        val labelOnRenderedEdge = room("str20-f2-a", label = "[9.999999999999,5]")
        for ((region, expected) in listOf(
            collapsedVertices to "vertices collapse",
            noRenderedArea to "Polygon degenerates",
            labelOnRenderedEdge to "Label leaves"
        )) {
            val error = load(second to plan(second, width = "200", rooms = region)).errors.single()
            assertEquals("str20-f2-a", error.regionId)
            assertTrue(error.toString(), error.reason.contains(expected) && error.reason.contains("Float"))
        }
    }

    private suspend fun load(vararg assets: Pair<FloorPlanEntry, String>): FloorPlanLoadResult {
        val files = assets.associate { (entry, json) -> entry.assetName to json }
        return FloorMapLoader.loadCatalog(assets.map { it.first }) { files.getValue(it) }
    }

    private fun plan(
        entry: FloorPlanEntry,
        width: String = "100",
        height: String = "40",
        rooms: String = room("${entry.key.buildingKey}-f${entry.key.floor}-a")
    ): String = """
        {"schemaVersion":2,"buildingKey":"${entry.key.buildingKey}","floor":${entry.key.floor},
         "coordinateSystem":{"width":$width,"height":$height,"units":"px","origin":"top-left"},
         "rooms":[$rooms]}
    """.trimIndent()

    private fun room(
        id: String,
        polygon: String = "[[0,0],[10,0],[10,10],[0,10]]",
        label: String = "[5,5]"
    ): String = """
        {"id":"$id","number":"007","polygon":$polygon,"labelPosition":$label,"type":"room","verified":true}
    """.trimIndent()
}
