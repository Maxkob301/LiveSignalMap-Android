package com.livesignalmap.mobile.ui.screens

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.livesignalmap.mobile.data.FloorMapLoader
import com.livesignalmap.mobile.data.FloorGeometry
import com.livesignalmap.mobile.data.FloorPlanCatalog
import com.livesignalmap.mobile.data.local.AppDatabase
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorCoordinates
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.data.network.ApiService
import com.livesignalmap.mobile.data.repository.HeatmapRepository
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.LiveSignalMeasurementResult
import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import com.livesignalmap.mobile.domain.service.NetworkMonitor
import com.livesignalmap.mobile.domain.service.SpeedTestService
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.measurement.SpeedTestState
import com.livesignalmap.mobile.ui.theme.LiveSignalMapTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.util.Locale
import kotlin.math.min

@RunWith(AndroidJUnit4::class)
class AuditoriumNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: AppDatabase
    private lateinit var heatmap: HeatmapViewModel
    private lateinit var measurement: MeasurementViewModel

    @After
    fun cleanUp() {
        if (::heatmap.isInitialized) heatmap.viewModelScope.cancel()
        if (::measurement.isInitialized) measurement.viewModelScope.cancel()
        if (::database.isInitialized) database.close()
    }

    @Test
    fun selectingAThenBUpdatesMeasurementThroughBottomNavigationAndPanel() {
        setScreen(
            listOf(
                AuditoriumMapRegionDto(42L, "STR20-F1-185", "room-a"),
                AuditoriumMapRegionDto(77L, "STR20-F1-127", "room-b")
            )
        )

        selectRegion(left = true)
        compose.onNodeWithText("Измерения").performClick()
        selectedRoom("185")

        compose.onNodeWithText("Карта").performClick()
        selectRegion(left = false)
        compose.onNodeWithText("Измерения").performClick()
        selectedRoom("127")

        compose.onNodeWithText("Карта").performClick()
        compose.onNodeWithText("Перейти к измерению").performClick()
        selectedRoom("127")

        compose.onNodeWithText("Убрать аудиторию").performClick()
        compose.onNodeWithText("Карта").performClick()
        compose.onNodeWithText("Измерения").performClick()
        compose.onNodeWithText("Измерение без аудитории").assertIsDisplayed()
    }

    @Test
    fun selectedRoomWithoutServerMappingRemainsVisibleThroughBothRoutes() {
        setScreen(listOf(AuditoriumMapRegionDto(42L, "STR20-F1-185", "room-a")))

        selectRegion(left = true)
        compose.onNodeWithText("Измерения").performClick()
        selectedRoom("185")

        compose.onNodeWithText("Карта").performClick()
        selectRegion(left = false)
        compose.onNodeWithText("Измерения").performClick()
        selectedRoom("127")
        compose.onNodeWithText("Для выбранного помещения пока нет серверного сопоставления").assertIsDisplayed()

        compose.onNodeWithText("Карта").performClick()
        compose.onNodeWithText("Перейти к измерению").performClick()
        selectedRoom("127")
    }

    @Test
    fun unavailableFloorPlanKeepsOtherTabsAccessible() {
        setScreen(emptyList(), plan = null)
        compose.onNodeWithText("План этажа недоступен").assertIsDisplayed()
        compose.onNodeWithText("Измерения").performClick()
        compose.onNodeWithText("Измерение без аудитории").assertIsDisplayed()
        compose.onNodeWithText("Статистика").performClick()
        compose.onNodeWithTag("statistics_list").assertIsDisplayed()
    }

    @Test
    fun lightDesignShowsMapSelectionMeasurementAndHistory() {
        verifyDesign(dark = false)
    }

    @Test
    fun darkDesignShowsMapSelectionMeasurementAndHistory() {
        verifyDesign(dark = true)
    }

    @Test
    fun compactDarkLayoutKeepsLongMetricsAndRetryReachableAtLargeFontSize() {
        var retries = 0
        setScreen(
            mappings = emptyList(),
            history = listOf(sampleMeasurement()),
            dark = true,
            compact = true,
            onRetry = { retries++ }
        )
        openHistory()
        val list = compose.onNodeWithTag("statistics_list")
        val locale = InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration.locales[0]
        val longValue = formatMeasurementValue(sampleMeasurement().downloadSpeed, locale)
        list.performScrollToNode(hasText(longValue))
        compose.onNodeWithText(longValue).assertIsDisplayed()
        list.performScrollToNode(hasText("Повторить отправку"))
        compose.onNodeWithText("Повторить отправку").performClick()
        compose.waitUntil(5_000) { retries == 1 }
    }

    @Test
    fun measurementStatesKeepCancelAndRepeatActions() {
        val state = androidx.compose.runtime.mutableStateOf<SpeedTestState>(SpeedTestState.Running)
        var cancellations = 0
        var restarts = 0
        compose.setContent {
            LiveSignalMapTheme {
                MeasurementControls(
                    state.value, Locale.US, mapOf(3L to "128"), true,
                    onStart = { restarts++ }, onCancel = { cancellations++ }
                )
            }
        }
        compose.onNodeWithText("Выполняется измерение…").assertIsDisplayed()
        compose.onNodeWithText("Отмена").performClick()
        assertEquals(1, cancellations)

        compose.runOnIdle { state.value = SpeedTestState.Error("Нет подключения") }
        compose.onNodeWithText("Нет подключения").assertIsDisplayed()
        compose.onNodeWithText("Повторить измерение").performClick()
        assertEquals(1, restarts)

        compose.runOnIdle {
            state.value = SpeedTestState.Success(
                LiveSignalMeasurementResult(
                    SpeedTestResult(downloadMbps = 126.48, uploadMbps = 34.18, latencyMs = 19.5),
                    NetworkTransport.WIFI, MeasurementMetadata(bssid = "02:00:00:00:00:01", rssi = -51),
                    3L, Instant.parse("2026-12-04T18:13:21Z"), CampusLocationStatus.INSIDE, null
                ),
                MeasurementSyncStatus.SYNCED, null
            )
        }
        compose.onNodeWithText("126.48").assertIsDisplayed()
        compose.onNodeWithText("34.18").assertIsDisplayed()
        compose.onNodeWithText("19.50").assertIsDisplayed()
        compose.onNodeWithText("Повторить измерение").performClick()
        assertEquals(2, restarts)
    }

    private fun verifyDesign(dark: Boolean) {
        val plan = runBlocking {
            FloorMapLoader.loadCatalog(ApplicationProvider.getApplicationContext())
                .plans.getValue(FloorPlanCatalog.defaultPlan.key)
        }
        val regions = plan.regions
        val auditorium = regions.first { it.id == "room_013" }
        val variant = if (dark) "dark" else "light"
        setScreen(
            mappings = listOf(AuditoriumMapRegionDto(3L, "STR20-F1-128", auditorium.id)),
            plan = plan,
            history = listOf(
                sampleMeasurement().copy(downloadSpeed = 126.48, uploadSpeed = 34.18, latencyMs = 19.5,
                    syncStatus = MeasurementSyncStatus.SYNCED, syncFailure = null),
                sampleMeasurement().copy(id = "failed", downloadSpeed = 64.125,
                    createdAt = System.currentTimeMillis() - 7_200_000)
            ),
            dark = dark,
            withAggregates = true
        )
        compose.onNodeWithText("Карта сети").assertIsDisplayed()
        compose.onNodeWithText("Последние 30 дней").performClick()
        compose.onNodeWithText("Последние 7 дней").performClick()
        compose.onNodeWithText("Последние 7 дней").assertIsDisplayed()
        compose.onNodeWithContentDescription("Обновить тепловую карту").performClick()
        saveScreenshot("overview-$variant")
        selectMappedRoom(regions, auditorium)
        compose.onNodeWithText("Помещение 128").assertIsDisplayed()
        compose.onAllNodesWithText("Замеров: 3").assertCountEquals(2)
        compose.onNodeWithText("Задержка: Нет данных").assertIsDisplayed()
        val mobileSelector = compose.onNode(hasText("Мобильная сеть") and hasClickAction())
        mobileSelector.performClick().assertIsSelected()
        saveScreenshot("map-$variant")
        compose.onNodeWithText("Перейти к измерению").performClick()
        selectedRoom("128")
        compose.onNodeWithText("Начать измерение").assertIsDisplayed()
        saveScreenshot("measurement-$variant")
        openHistory()
        compose.onNodeWithTag("statistics_list").performScrollToNode(hasText("Повторить отправку"))
        compose.onNodeWithText("Повторить отправку").assertIsDisplayed()
        saveScreenshot("history-$variant")
    }

    @Test
    fun statisticsOverviewChartDetailsAndHistoryInLightTheme() = verifyStatistics(false)

    @Test
    fun statisticsOverviewChartDetailsAndHistoryInDarkTheme() = verifyStatistics(true)

    @Test
    fun activeMeasurementSurvivesNavigationAndRefreshesLocalStatistics() {
        val result = CompletableDeferred<SpeedTestResult>()
        setScreen(mappings = emptyList(), measure = { result.await() })
        compose.onNodeWithText("Статистика").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("История пока пуста").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("История пока пуста").assertIsDisplayed()
        saveScreenshot("statistics-empty")
        compose.onNodeWithText("Перейти к измерению").performClick()
        compose.runOnIdle { measurement.startMeasurement() }
        compose.onNodeWithText("Выполняется измерение…").assertIsDisplayed()
        compose.onNodeWithText("Статистика").performClick()
        compose.onNodeWithText("Измерения").performClick()
        compose.onNodeWithText("Выполняется измерение…").assertIsDisplayed()
        compose.onNodeWithText("Статистика").performClick()
        result.complete(SpeedTestResult(120.0, 40.0, null))
        val summary = compose.onNodeWithText("Средняя загрузка")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Средняя загрузка").fetchSemanticsNodes().isNotEmpty() }
        summary.assertIsDisplayed()
        compose.onNode(hasText("Измерения") and hasClickAction()).performClick()
        compose.onNodeWithText("Повторить измерение").assertIsDisplayed()
    }

    private fun verifyStatistics(dark: Boolean) {
        val variant = if (dark) "dark" else "light"
        val locale = if (dark) Locale.forLanguageTag("ru-RU") else Locale.US
        val now = System.currentTimeMillis()
        val rows = (0..5).map { i ->
            sampleMeasurement().copy(
                id = "stats-$i", downloadSpeed = 64.125 + i * (if (i % 2 == 0) 10 else 4),
                uploadSpeed = 24.5 + i, latencyMs = if (i % 2 == 0) 15.125 + i else null,
                syncStatus = if (i == 5) MeasurementSyncStatus.FAILED else MeasurementSyncStatus.SYNCED,
                createdAt = now - (8 - i) * (8 - i) * 60_000
            )
        }
        setScreen(mappings = listOf(AuditoriumMapRegionDto(3L, "STR20-F1-185", "room-a")),
            history = rows + rows.first().copy(id = "mobile", networkType = "MOBILE", latencyMs = null),
            dark = dark, systemLocale = locale)
        compose.onNodeWithText("Статистика").performClick()
        val list = compose.onNodeWithTag("statistics_list")
        list.performScrollToNode(hasText("Средняя загрузка"))
        compose.onNodeWithText("Средняя загрузка").assertIsDisplayed()
        saveScreenshot("statistics-overview-$variant")
        list.performScrollToIndex(5)
        compose.onNodeWithTag("statistics_chart").performTouchInput { click(center) }
        list.performScrollToNode(hasTestTag("selected_chart_point"))
        compose.onNodeWithText("Выбранная точка:", substring = true).assertIsDisplayed()
        val selected = if (dark) "84,13 Мбит/с" else "84.13 Мбит/с"
        compose.onNodeWithText("Выбранная точка: $selected", substring = true).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("moving_average_switch"))
        compose.onNodeWithTag("moving_average_switch").performClick().assertIsOn()
        list.performScrollToIndex(5)
        saveScreenshot("statistics-chart-$variant")
        list.performScrollToNode(hasText("Расширенная статистика"))
        compose.onNodeWithText("Расширенная статистика").performClick()
        list.performScrollToIndex(6)
        compose.onNodeWithText("Дисперсия").assertIsDisplayed()
        compose.onNodeWithText("P90").assertIsDisplayed()
        saveScreenshot("statistics-details-$variant")
        list.performScrollToNode(hasText("История"))
        compose.onNodeWithText("История").performClick()
        list.performScrollToNode(hasText("Повторить отправку"))
        compose.onNodeWithText("Повторить отправку").assertIsDisplayed()
        saveScreenshot("statistics-history-$variant")
        list.performScrollToNode(hasText("Мобильная сеть"))
        compose.onNode(hasText("Мобильная сеть") and hasClickAction()).performClick()
        compose.onNodeWithText("Последние 30 дней").performClick()
        compose.onNodeWithText("Последние 24 часа").performClick()
        compose.onNodeWithText("Последние 24 часа").assertIsDisplayed()
    }

    private fun openHistory() {
        compose.onNodeWithText("Статистика").performClick()
        compose.onNodeWithText("История").performClick()
    }

    private fun selectMappedRoom(regions: List<FloorRegion>, region: FloorRegion) {
        val points = regions.flatMap { it.polygon }
        val minX = points.minOf { it.x }
        val minY = points.minOf { it.y }
        val mapWidth = points.maxOf { it.x } - minX
        val mapHeight = points.maxOf { it.y } - minY
        val padding = with(compose.density) { 24.dp.toPx() }
        compose.onNodeWithTag("floor_plan").performTouchInput {
            val scale = min((width - padding * 2) / mapWidth, (height - padding * 2) / mapHeight)
            val x = center.x + (region.labelPosition.x - minX - mapWidth / 2) * scale
            val y = center.y + (region.labelPosition.y - minY - mapHeight / 2) * scale
            click(Offset(x, y))
        }
    }

    private fun saveScreenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureDesign") != "true") return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        try {
            val output = File(instrumentation.targetContext.filesDir, "design-${name}.png")
            output.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            image.recycle()
        }
    }

    private fun sampleMeasurement() = MeasurementEntity(
        id = "design-sample", networkType = "WIFI", downloadSpeed = 123456789.12,
        uploadSpeed = 34.18, latencyMs = null, bssid = null, rssi = null, operator = null,
        auditoriumId = 3L, createdAt = System.currentTimeMillis() - 3_600_000, syncStatus = MeasurementSyncStatus.FAILED,
        capturedByApp = true, campusLocationStatus = CampusLocationStatus.INSIDE,
        syncFailure = MeasurementSyncFailure.NETWORK_ERROR
    )

    private fun setScreen(
        mappings: List<AuditoriumMapRegionDto>,
        plan: FloorPlan? = testPlan(),
        history: List<MeasurementEntity> = emptyList(),
        dark: Boolean = false,
        compact: Boolean = false,
        withAggregates: Boolean = false,
        onRetry: () -> Unit = {},
        measure: (suspend () -> SpeedTestResult)? = null,
        systemLocale: Locale? = null
    ) {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).build()
        runBlocking { history.forEach { database.measurementDao().insert(it) } }
        heatmap = HeatmapViewModel(HeatmapRepository(object : ApiService {
            override suspend fun getWifiHeatmap(from: String, to: String): List<WifiHeatmapDto> =
                if (withAggregates) listOf(WifiHeatmapDto(3L, "128", "Стромынка", 66.625, 16.04, 16.125, 3)) else emptyList()
            override suspend fun getMobileHeatmap(from: String, to: String): List<MobileHeatmapDto> =
                if (withAggregates) listOf(MobileHeatmapDto(3L, "128", "Стромынка", "Тестовый оператор", 64.125, 13.375, null, 3)) else emptyList()
            override suspend fun getAuditoriumMapRegions() = mappings
        }))
        measurement = MeasurementViewModel(
            repository = MeasurementRepository(database.measurementDao()),
            speedTestService = object : SpeedTestService {
                override suspend fun measure(): SpeedTestResult = measure?.invoke() ?: error("Unexpected speed test")
            },
            networkMonitor = object : NetworkMonitor {
                override val networkState = MutableStateFlow(
                    if (measure == null) NetworkState.DISCONNECTED else NetworkState(1, NetworkTransport.WIFI, true, true, false)
                )
                override fun getCurrentState() = networkState.value
            },
            metadataSource = object : MeasurementMetadataSource {
                override suspend fun <T> withSession(
                    network: NetworkState,
                    operation: suspend (MeasurementMetadataSource.Session) -> T
                ): T = operation { MeasurementMetadata(bssid = "02:00:00:00:00:01") }
            },
            campusLocationChecker = { CampusLocationCheck(CampusLocationStatus.INSIDE, null, Long.MAX_VALUE) },
            enqueueMeasurementRetry = { onRetry() }
        )
        compose.runOnUiThread {
            val transparent = android.graphics.Color.TRANSPARENT
            val barStyle = if (dark) SystemBarStyle.dark(transparent)
                else SystemBarStyle.light(transparent, transparent)
            compose.activity.enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        }
        compose.setContent {
            LiveSignalMapTheme(darkTheme = dark) {
                val density = LocalDensity.current
                val configuration = android.content.res.Configuration(LocalConfiguration.current).apply {
                    if (systemLocale != null) setLocale(systemLocale)
                }
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, if (compact) 1.6f else 1f),
                    LocalConfiguration provides configuration
                ) {
                    Box(if (compact) Modifier.width(320.dp) else Modifier) {
                        MainScreen(
                            plan, heatmap, measurement,
                            NetworkState(1, NetworkTransport.WIFI, true, true, false)
                        )
                    }
                }
            }
        }
    }

    private fun testPlan(): FloorPlan {
        val regions = listOf(region("room-a", "185", 0f), region("room-b", "127", 50f))
        val bounds = FloorGeometry.bounds(regions)
        return FloorPlan(FloorPlanCatalog.defaultPlan.key,
            FloorCoordinates(bounds.width, bounds.height, "px", "top-left"), bounds, regions)
    }

    private fun region(id: String, number: String, x: Float) = FloorRegion(
        id = id,
        number = number,
        polygon = listOf(Offset(x, 0f), Offset(x + 50f, 0f), Offset(x + 50f, 200f), Offset(x, 200f)),
        labelPosition = Offset(x + 25f, 100f),
        type = "room",
        verified = true
    )

    private fun selectRegion(left: Boolean) {
        compose.onNodeWithTag("floor_plan").performTouchInput {
            val xOffset = min(width * 0.15f, height * 0.08f)
            val yOffset = min(height * 0.19f, width * 0.24f)
            click(Offset(center.x + if (left) -xOffset else xOffset, center.y - yOffset))
        }
    }

    private fun selectedRoom(number: String) {
        compose.onNodeWithText("Аудитория для нового замера: $number").assertIsDisplayed()
    }
}
