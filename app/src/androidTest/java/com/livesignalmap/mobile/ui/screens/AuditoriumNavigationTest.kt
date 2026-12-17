package com.livesignalmap.mobile.ui.screens

import com.livesignalmap.mobile.data.MLabConsentStore

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.swipe
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.livesignalmap.mobile.data.FloorMapLoader
import com.livesignalmap.mobile.data.MLabMeasurementQuota
import com.livesignalmap.mobile.BuildConfig
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.AppModeStore
import com.livesignalmap.mobile.data.FloorGeometry
import com.livesignalmap.mobile.data.FloorPlanCatalog
import com.livesignalmap.mobile.data.local.AppDatabase
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorCoordinates
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.data.network.ApiService
import com.livesignalmap.mobile.data.network.MeasurementApi
import com.livesignalmap.mobile.data.repository.HeatmapRepository
import com.livesignalmap.mobile.data.repository.DemoHeatmapSource
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.data.sync.MeasurementServerQuota
import com.livesignalmap.mobile.data.sync.MeasurementSender
import com.livesignalmap.mobile.data.sync.MeasurementSynchronizer
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.LiveSignalMeasurementResult
import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import com.livesignalmap.mobile.domain.service.CampusLocationChecker
import com.livesignalmap.mobile.domain.service.NetworkMonitor
import com.livesignalmap.mobile.domain.service.SpeedTestService
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.components.FloorPlanTransform
import com.livesignalmap.mobile.ui.components.FloorPlanZoom
import com.livesignalmap.mobile.ui.components.DrawingBounds
import com.livesignalmap.mobile.ui.components.INDICATOR_NO_SPACE
import com.livesignalmap.mobile.ui.components.INDICATOR_OUTSIDE_VIEWPORT
import com.livesignalmap.mobile.ui.components.QualityIndicatorImages
import com.livesignalmap.mobile.ui.components.QualityIndicatorStyle
import com.livesignalmap.mobile.ui.components.qualityIndicatorPixelSize
import com.livesignalmap.mobile.ui.components.qualityIndicatorTopLeft
import com.livesignalmap.mobile.ui.components.selectQualityIndicatorSize
import com.livesignalmap.mobile.ui.mapper.NetworkQuality
import com.livesignalmap.mobile.ui.measurement.SpeedTestState
import com.livesignalmap.mobile.ui.theme.LiveSignalMapTheme
import com.livesignalmap.mobile.ui.theme.LightSignalColors
import com.livesignalmap.mobile.ui.theme.DarkSignalColors
import com.livesignalmap.mobile.ui.theme.DarkColorScheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import kotlin.math.min

@RunWith(AndroidJUnit4::class)
class AuditoriumNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: AppDatabase
    private lateinit var heatmap: HeatmapViewModel
    private lateinit var measurement: MeasurementViewModel
    private val measurementTabLabel: String
        get() = ApplicationProvider.getApplicationContext<Context>().getString(R.string.navigation_measurement)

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
        compose.onNodeWithText(measurementTabLabel).performClick()
        selectedRoom("185")

        compose.onNodeWithText("Выбрать на карте").performClick()
        selectRegion(left = false)
        compose.onNodeWithText(measurementTabLabel).performClick()
        selectedRoom("127")

        compose.onNodeWithText("Карта").performClick()
        compose.onNodeWithText("Измерить скорость").performClick()
        selectedRoom("127")

        compose.onNodeWithText("Убрать аудиторию").performClick()
        compose.onNodeWithText("Карта").performClick()
        compose.onNodeWithText(measurementTabLabel).performClick()
        compose.onNodeWithText("Измерение без аудитории").assertIsDisplayed()
    }

    @Test
    fun unmonitoredRoomStaysSelectedWithoutMeasurementActionOnMap() {
        setScreen(listOf(AuditoriumMapRegionDto(42L, "STR20-F1-185", "room-a")))

        selectRegion(left = true)
        compose.onNodeWithText(measurementTabLabel).performClick()
        selectedRoom("185")

        compose.onNodeWithText("Карта").performClick()
        selectRegion(left = false)
        compose.onNodeWithText("Вне зоны мониторинга").assertIsDisplayed()
        compose.onNodeWithText("Измерить скорость").assertDoesNotExist()
        compose.onNodeWithText(measurementTabLabel).performClick()
        selectedRoom("127")
        compose.onNodeWithText("Для выбранного помещения пока нет серверного сопоставления").assertIsDisplayed()
    }

    @Test
    fun unavailableFloorPlanKeepsOtherTabsAccessible() {
        setScreen(emptyList(), plan = null)
        compose.onNodeWithText("План этажа недоступен").assertIsDisplayed()
        compose.onNodeWithTag("floor_switcher").assertDoesNotExist()
        compose.onNodeWithText(measurementTabLabel).performClick()
        compose.onNodeWithText("Измерение без аудитории").assertIsDisplayed()
        compose.onNodeWithText("Статистика").performClick()
        compose.onNodeWithTag("statistics_list").assertIsDisplayed()
    }

    @Test
    fun multifloorShowsLayerDataAndPreservesHistoryWithoutNewHttpRequests() {
        val requests = ConcurrentLinkedQueue<String>()
        val plans = demoPlans()
        setScreen(emptyList(), plans = { plans }, api = multifloorApi(requests), history = listOf(
            sampleMeasurement().copy(id = "floor-1", auditoriumId = 11L),
            sampleMeasurement().copy(id = "floor-3", auditoriumId = 33L),
            sampleMeasurement().copy(id = "unknown", auditoriumId = 99L)
        ))
        waitForDirectory()
        floor(1).assertIsSelected()
        assertFloorSwitcherAboveMap(1..3)
        assertEquals(3, requests.size)
        operatorControl().assertDoesNotExist()
        val legend = compose.onNodeWithContentDescription("Легенда качества сети")
        val legendMetric = compose.onNodeWithText("Качество по медианной скорости скачивания")
        legendMetric.assertDoesNotExist()
        saveScreenshot("stage3a-wifi-light")
        legend.performClick().assertIsOn()
        legendMetric.assertIsDisplayed()
        compose.onNodeWithText("Низкая: от 0 до 20 Мбит/с, не включая 20").assertIsDisplayed()
        compose.onNodeWithText("Нет данных о скорости").assertIsDisplayed()
        compose.onNodeWithText("Приблизьте карту, чтобы увидеть подробные индикаторы").assertIsDisplayed()
        compose.onNodeWithTag("floor_plan").assertIsDisplayed()
        saveScreenshot("stage3a-legend-light")
        legend.performClick().assertIsOff()
        legendMetric.assertDoesNotExist()

        compose.onNodeWithText("Последние 30 дней").performClick()
        compose.onNodeWithText("Последние 7 дней").performClick()
        waitForRequests(requests, 5)
        saveScreenshot("multifloor-light")
        tapDemoRoom(plans[0])
        cardText("Замеров: 7").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Оператор А").assertDoesNotExist()
        saveScreenshot("multifloor-selected-room")
        networkTab("Мобильная сеть", card = true).performScrollTo().performClick().assertIsSelected()
        networkTab("Мобильная сеть").assertIsSelected()
        cardText("Замеров: 4").performScrollTo().assertIsDisplayed()
        operatorControl().assertIsDisplayed()
        operatorControl().performClick()
        operatorOption("Все операторы").assertIsSelected()
        saveScreenshot("stage3a-operator-menu-light", window = true)
        operatorOption("Оператор А").performClick()
        cardText("Оператор А").performScrollTo().assertIsDisplayed()
        cardText("Замеров: 4").performScrollTo().assertIsDisplayed()
        saveScreenshot("stage3a-mobile-card-light")
        networkTab("Wi-Fi").performClick().assertIsSelected()
        networkTab("Wi-Fi", card = true).performScrollTo().assertIsSelected()
        operatorControl().assertDoesNotExist()
        cardText("Замеров: 7").performScrollTo().assertIsDisplayed()
        networkTab("Мобильная сеть").performClick()

        floor(3).performClick().assertIsSelected()
        compose.onNodeWithText("Стромынка, 20 • 3 этаж").assertIsDisplayed()
        compose.onNodeWithText("Помещение 201").assertDoesNotExist()
        compose.onNodeWithText("Последние 7 дней").assertIsDisplayed()
        networkTab("Мобильная сеть").assertIsSelected()
        saveScreenshot("multifloor-selected-floor")
        tapDemoRoom(plans[2])
        assertEquals("Оператор А", heatmap.uiState.value.selectedOperator)
        cardText("Нет данных").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Замеров: 11").assertDoesNotExist()
        selectOperatorThroughUi("Все операторы")
        cardText("Замеров: 11").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Оператор А").assertDoesNotExist()
        networkTab("Wi-Fi", card = true).performScrollTo().performClick()
        cardText("Замеров: 9").performScrollTo().assertIsDisplayed()
        networkTab("Мобильная сеть", card = true).performScrollTo().performClick()

        floor(2).performClick()
        compose.onNodeWithText("На этом этаже недостаточно данных за выбранный период").assertIsDisplayed()
        saveScreenshot("multifloor-empty-floor")
        compose.onNodeWithText(measurementTabLabel).performClick()
        compose.onNodeWithText("Измерение без аудитории").assertIsDisplayed()
        openHistory()
        for (label in listOf("201 (Стромынка, 20 • 1 этаж)", "201 (Стромынка, 20 • 3 этаж)", "99")) {
            val row = hasText("Аудитория: $label")
            compose.onNodeWithTag("statistics_list").performScrollToNode(row)
            compose.onNode(row).assertIsDisplayed()
        }
        compose.onNodeWithText("Карта").performClick()
        floor(2).assertIsSelected()
        assertEquals(5, requests.size)
    }

    @Test
    fun operatorChangesKeepCameraAndUseTheSameLayerAsTheRoomCard() {
        val requests = ConcurrentLinkedQueue<String>()
        val plans = demoPlans()
        setScreen(emptyList(), plans = { plans }, api = multifloorApi(requests))
        waitForDirectory()
        networkTab("Мобильная сеть").performClick()
        val overall = cameraImage()
        selectOperatorThroughUi("Оператор А")
        val filtered = cameraImage()
        check(!overall.sameAs(filtered)) { "The operator has a different quality band on the map" }
        val palette = LightSignalColors.heatmap
        check(overall.containsColor(palette.medium.toArgb()) && !overall.containsColor(palette.low.toArgb()))
        check(filtered.containsColor(palette.low.toArgb()) && !filtered.containsColor(palette.medium.toArgb()))
        tapDemoRoom(plans[0])
        val resources = compose.activity.resources
        val speed = formatMeasurementValue(12.0, resources.configuration.locales[0])
        cardText(resources.getString(R.string.map_speed_value, speed)).performScrollTo().assertIsDisplayed()
        networkTab("Wi-Fi", card = true).performScrollTo().performClick()
        cardText("Замеров: 7").performScrollTo().assertIsDisplayed()
        networkTab("Мобильная сеть", card = true).performScrollTo().performClick()
        floor(3).performClick()
        selectOperatorThroughUi("Все операторы")
        zoomDemoMap()
        val zoomed = cameraImage()
        val maps = listOf(overall, filtered, zoomed)
        try {
            selectOperatorThroughUi("Оператор В")
            floor(3).assertIsSelected()
            selectOperatorThroughUi("Все операторы")
            cameraImage().let { restored ->
                try { check(zoomed.sameAs(restored)) } finally { restored.recycle() }
            }
            assertEquals(3, requests.size)
        } finally {
            maps.forEach(Bitmap::recycle)
        }
    }

    @Test
    fun auditoriumCardShowsZeroSpeedAndAnOperatorWithNoDataOnAnotherFloor() {
        val requests = ConcurrentLinkedQueue<String>()
        val plans = demoPlans()
        val api = multifloorApi(requests, mobileReadings = {
            listOf(demoReading(11, 0, 4, "Оператор А"), demoReading(33, 87, 5))
        })
        setScreen(emptyList(), plans = { plans }, api = api)
        waitForDirectory()
        networkTab("Мобильная сеть").performClick()
        selectOperatorThroughUi("Оператор А")
        tapDemoRoom(plans[0])
        val resources = compose.activity.resources
        val zero = formatMeasurementValue(0.0, resources.configuration.locales[0])
        cardText(resources.getString(R.string.map_speed_value, zero)).performScrollTo().assertIsDisplayed()
        cardText("Низкое качество").performScrollTo().assertIsDisplayed()
        cardText("Замеров: 4").performScrollTo().assertIsDisplayed()
        cardText("Установок приложения: 3").performScrollTo().assertIsDisplayed()
        val card = compose.onNodeWithTag("auditorium_card")
        val filledHeight = card.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        floor(3).performClick().assertIsSelected()
        tapDemoRoom(plans[2])
        cardText("Оператор А").performScrollTo().assertIsDisplayed()
        cardText("Нет данных").performScrollTo().assertIsDisplayed()
        val emptyHeight = card.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        check(filledHeight - emptyHeight >= 72.dp)
        val emptyScroll = compose.onNodeWithTag("auditorium_card_scroll").fetchSemanticsNode()
        assertEquals(0f, emptyScroll.config[SemanticsProperties.VerticalScrollAxisRange].maxValue())
        assertEquals(3, requests.size)
        saveScreenshot("stage3c-no-data")
    }

    @Test
    fun compactOperatorMenuPreservesSelectionOnFailureAndRestoresEachAppMode() {
        val requests = ConcurrentLinkedQueue<String>()
        val plans = demoPlans()
        val mode = AppModeStore()
        val longOperator = "Оператор с длинным названием мобильной сети"
        val overall = listOf(demoReading(11, 38, 4))
        val options = (1..9).map { demoReading(11, 12, 3, "Оператор $it") }
        val results = AtomicReference<List<String>?>(overall + options + demoReading(11, 12, 3, longOperator))
        setScreen(
            emptyList(), plans = { plans }, api = multifloorApi(requests, mobileReadings = results::get),
            dark = true, compact = true, appMode = mode,
            useSystemFontScale = compose.activity.resources.configuration.fontScale == 1.6f,
            demoSource = DemoHeatmapSource { "D1\t201\tstr20-f1-main\tstr20-f1-corridor" }
        )
        waitForDirectory()
        networkTab("Мобильная сеть").performClick()
        val layouts = mutableListOf<TextLayoutResult>()
        networkTab("Мобильная сеть")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val label = layouts.single()
        check(label.lineCount == 1 || label.getLineEnd(0, visibleEnd = true) == "Мобильная".length)
        saveScreenshot("stage3a-compact-mobile-dark")
        val period = compose.onNode(hasText("Последние 30 дней") and hasClickAction())
        check(period.fetchSemanticsNode().boundsInRoot.bottom <= operatorControl().fetchSemanticsNode().boundsInRoot.top)
        operatorControl().performClick()
        operatorOption(longOperator).performScrollTo().assertIsDisplayed().performClick()
        operatorControl().assertIsDisplayed()
        assertEquals(longOperator, heatmap.uiState.value.selectedOperator)
        tapDemoRoom(plans[0])
        val compactScroll = compose.onNodeWithTag("auditorium_card_scroll").fetchSemanticsNode()
        check(compactScroll.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0f)
        saveScreenshot("stage3c-compact-header")
        val compactMobileTab = networkTab("Мобильная сеть", card = true).performScrollTo().assertIsDisplayed()
        val target = compactMobileTab.getUnclippedBoundsInRoot()
        check(target.right - target.left >= 48.dp && target.bottom - target.top >= 48.dp)
        compose.onNode(hasText("Замеров: 3") and hasAnyAncestor(hasTestTag("auditorium_card")))
            .performScrollTo().assertIsDisplayed()
        val compactMeasure = cardText("Измерить скорость").assertIsDisplayed().getUnclippedBoundsInRoot()
        check(compactMeasure.bottom - compactMeasure.top >= 48.dp)
        saveScreenshot("stage3c-compact-metrics")

        results.set(null)
        compose.onNodeWithContentDescription("Обновить тепловую карту").performClick()
        compose.waitUntil(5_000) { heatmap.uiState.value.mobile is HeatmapLayerState.Failed }
        assertEquals(longOperator, heatmap.uiState.value.selectedOperator)
        compose.onNodeWithTag("floor_plan").assertIsDisplayed()
        compose.onNodeWithTag("auditorium_card").assertIsDisplayed()
        val cachedNotice = hasText("Не удалось обновить измерения. Показаны последние загруженные данные.")
        val inCard = hasAnyAncestor(hasTestTag("auditorium_card"))
        compose.onNode(cachedNotice and !inCard).performScrollTo().assertIsDisplayed()
        compose.onNode(cachedNotice and inCard).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Замеров: 3") and hasAnyAncestor(hasTestTag("auditorium_card")))
            .performScrollTo().assertIsDisplayed()
        val map = compose.onNodeWithTag("floor_plan")
        val mapNode = map.fetchSemanticsNode()
        val beforeZoom = mapNode.config[FloorPlanZoom]
        val mapBounds = mapNode.boundsInRoot
        val noticeBounds = compose.onNodeWithTag("floor_status_panel").fetchSemanticsNode().boundsInRoot
        val cardBounds = compose.onNodeWithTag("auditorium_card").fetchSemanticsNode().boundsInRoot
        // A vertical pinch in the Canvas gutter stays clear of both overlays.
        val gutter = minOf(noticeBounds.left, cardBounds.left) - mapBounds.left
        check(gutter > 0f) { "No uncovered Canvas area beside the notice and card" }
        map.performTouchInput {
            val focus = Offset(gutter / 2f, center.y)
            val start = Offset(0f, height * 0.10f)
            val end = Offset(0f, height * 0.27f)
            pinch(focus - start, focus - end, focus + start, focus + end)
        }
        val afterZoom = map.fetchSemanticsNode().config[FloorPlanZoom]
        println("Compact map zoom: $beforeZoom -> $afterZoom")
        check(afterZoom > beforeZoom) { "Pinch must zoom the map with the card and cache error visible" }
        val close = compose.onNode(hasTestTag("auditorium_card_close") and hasClickAction())
            .performScrollTo().assertIsDisplayed()
        val closeNode = close.fetchSemanticsNode()
        with(closeNode.layoutInfo.density) {
            val width = closeNode.size.width.toDp()
            val height = closeNode.size.height.toDp()
            println("Compact close target: $width × $height")
            check(width >= 48.dp && height >= 48.dp) { "Close target measures $width × $height" }
        }
        close.performClick()
        compose.onNodeWithTag("auditorium_card").assertDoesNotExist()

        results.set(overall + demoReading(11, 12, 3, longOperator))
        val beforeDemo = requests.size
        compose.runOnIdle { mode.select(AppMode.DEMO) }
        compose.waitUntil(5_000) { heatmap.uiState.value.appMode == AppMode.DEMO && !heatmap.uiState.value.isLoading }
        compose.onNodeWithText("Демо-режим. Синтетические данные").assertIsDisplayed()
        selectOperatorThroughUi("Демо-оператор А")
        assertEquals(beforeDemo, requests.size)
        compose.runOnIdle { mode.select(AppMode.MAIN) }
        compose.waitUntil(5_000) { heatmap.uiState.value.appMode == AppMode.MAIN && !heatmap.uiState.value.isLoading }
        assertEquals(longOperator, heatmap.uiState.value.selectedOperator)
        compose.runOnIdle { mode.select(AppMode.DEMO) }
        compose.waitUntil(5_000) { heatmap.uiState.value.appMode == AppMode.DEMO && !heatmap.uiState.value.isLoading }
        assertEquals("Демо-оператор А", heatmap.uiState.value.selectedOperator)
        compose.runOnIdle { mode.select(AppMode.MAIN) }
        compose.waitUntil(5_000) { heatmap.uiState.value.appMode == AppMode.MAIN && !heatmap.uiState.value.isLoading }
        assertEquals(longOperator, heatmap.uiState.value.selectedOperator)

        results.set(overall)
        period.performClick()
        compose.onNodeWithText("Последние 7 дней").performClick()
        waitForDirectory()
        assertEquals(null, heatmap.uiState.value.selectedOperator)
        assertEquals(emptyList<String>(), heatmap.uiState.value.availableOperators)
        operatorControl().performClick()
        operatorOption("Все операторы").assertIsSelected()
        operatorOption(longOperator).assertDoesNotExist()
        operatorOption("Все операторы").performClick()
        compose.onNodeWithContentDescription("Легенда качества сети").performClick().assertIsOn()
        compose.onNodeWithText("Качество по медианной скорости скачивания").performScrollTo().assertIsDisplayed()
        saveScreenshot("stage3a-compact-legend-dark")
        compose.onNodeWithContentDescription("Легенда качества сети").performScrollTo().performClick().assertIsOff()
    }

    @Test
    fun multifloorRestoresEachCameraAndActivityStateAndFallsBackFromMissingFloor() {
        val plans = demoPlans()
        val available = mutableStateOf(plans)
        setScreen(emptyList(), plans = { available.value }, api = multifloorApi(ConcurrentLinkedQueue()))
        waitForDirectory()
        val firstDefault = cameraImage()
        zoomDemoMap()
        val firstZoomed = cameraImage()
        check(!firstDefault.sameAs(firstZoomed))
        floor(3).performClick()
        val thirdDefault = cameraImage()
        zoomDemoMap()
        val thirdZoomed = cameraImage()
        check(!thirdDefault.sameAs(thirdZoomed))
        floor(1).performClick()
        check(firstZoomed.sameAs(cameraImage()))
        floor(3).performClick()
        check(thirdZoomed.sameAs(cameraImage()))

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent(content = screenContent) }
        floor(3).assertIsSelected()
        check(thirdZoomed.sameAs(cameraImage()))
        floor(1).performClick()
        check(firstZoomed.sameAs(cameraImage()))
        floor(3).performClick()
        compose.runOnIdle { available.value = plans.take(2) }
        floor(1).assertIsSelected()
        floor(3).assertDoesNotExist()
        check(firstZoomed.sameAs(cameraImage()))
        listOf(firstDefault, firstZoomed, thirdDefault, thirdZoomed).forEach { it.recycle() }
    }

    @Test
    fun multifloorKeepsTheAuditoriumOfAnActiveMeasurement() {
        val result = CompletableDeferred<SpeedTestResult>()
        val plans = demoPlans()
        setScreen(emptyList(), plans = { plans }, api = multifloorApi(ConcurrentLinkedQueue()), measure = { result.await() })
        waitForDirectory()
        tapDemoRoom(plans[0])
        compose.onNodeWithText("Измерить скорость").performClick()
        selectedRoom("201 (Стромынка, 20 • 1 этаж)")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val packageName = instrumentation.targetContext.packageName
        instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.ACCESS_FINE_LOCATION)
        compose.onNodeWithText("Начать измерение").performClick()
        compose.onNodeWithText("Выполняется измерение…").assertIsDisplayed()
        compose.onNodeWithText("Карта").performClick()
        floor(3).performClick()
        tapDemoRoom(plans[2])
        compose.onNodeWithText("Измерить скорость").performClick()
        selectedRoom("201 (Стромынка, 20 • 3 этаж)")
        compose.onNodeWithText("Выполняется измерение…").assertIsDisplayed()
        result.complete(SpeedTestResult(120.0, 40.0, null))
        compose.waitUntil(5_000) { measurement.speedTestState.value is SpeedTestState.Success }
        val saved = runBlocking { database.measurementDao().observeAll().first().single() }
        assertEquals(11L, saved.auditoriumId)
    }

    @Test
    fun multifloorDarkAndCompactDesign() {
        val plans = demoPlans()
        setScreen(emptyList(), plans = { plans }, api = multifloorApi(ConcurrentLinkedQueue()), dark = true, compact = true)
        waitForDirectory()
        floor(3).performClick().assertIsSelected()
        compose.onNodeWithText("Стромынка, 20 • 3 этаж").assertIsDisplayed()
        val labelLayout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Статистика").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(labelLayout)
        }
        val statisticsLabel = labelLayout.single()
        saveScreenshot("multifloor-dark-compact")
        val labelLength = statisticsLabel.layoutInput.text.length
        val lastGlyph = statisticsLabel.getBoundingBox(labelLength - 1)
        check(statisticsLabel.lineCount == 1 && !statisticsLabel.didOverflowHeight &&
            statisticsLabel.getLineEnd(0, visibleEnd = true) == labelLength &&
            lastGlyph.right <= statisticsLabel.size.width + 1f
        ) {
            "The statistics label must fit at 320 dp: ${statisticsLabel.size}, last glyph=$lastGlyph"
        }
        tapDemoRoom(plans[2])
        compose.onNodeWithText("Помещение 201").assertIsDisplayed()
        saveScreenshot("multifloor-dark-compact-room")
        val beforePan = cameraImage()
        compose.onNodeWithTag("floor_plan").performTouchInput {
            swipe(Offset(width * 0.35f, height * 0.44f), Offset(width * 0.35f, height * 0.29f))
        }
        val afterPan = cameraImage()
        check(!beforePan.sameAs(afterPan)) { "The map must move while the card stays open" }
        beforePan.recycle()
        afterPan.recycle()
        cardText("Замеров: 9").performScrollTo().assertIsDisplayed()
        networkTab("Мобильная сеть", card = true).performScrollTo().performClick()
        cardText("Замеров: 11").performScrollTo().assertIsDisplayed()
        saveScreenshot("multifloor-dark-compact-scrolled")
        floor(2).performClick().assertIsSelected()
        compose.onNodeWithTag("auditorium_card").assertDoesNotExist()
    }

    @Test
    fun multifloorDarkDesign() {
        val plans = demoPlans()
        setScreen(emptyList(), plans = { plans }, api = multifloorApi(ConcurrentLinkedQueue()), dark = true)
        waitForDirectory()
        floor(3).performClick()
        tapDemoRoom(plans[2])
        networkTab("Мобильная сеть", card = true).performScrollTo().performClick()
        cardText("Замеров: 11").performScrollTo().assertIsDisplayed()
        saveScreenshot("multifloor-dark")
    }

    @Test
    fun realPlanComparisonInLightTheme() = captureRealPlanComparison(dark = false)

    @Test
    fun realPlanComparisonInDarkTheme() = captureRealPlanComparison(dark = true)

    @Test
    fun realDemoMultipartRoomAndUnboundRoomKeepTheirHitTargets() {
        val requests = ConcurrentLinkedQueue<String>()
        val plans = openRealDemoMap(dark = false, requests = requests)
        val second = plans.single { it.key.floor == 2 }
        val state = heatmap.uiState.value
        val bindings = state.directory.mappings.filter { it.roomCode == "STR20-F2-R-1xs" }
        assertEquals(3, bindings.size)
        val anchor = floorQualityAnchors(second, bindings).single()
        val room = checkNotNull(state.wifi.data?.single { it.auditoriumId == anchor.auditoriumId })
        val resources = compose.activity.resources
        val speed = formatMeasurementValue(checkNotNull(room.medianDownloadSpeed), resources.configuration.locales[0])
        val wifiMetric = resources.getString(R.string.map_speed_value, speed)
        floor(2).performClick()
        val legend = compose.onNodeWithContentDescription("Легенда качества сети")
        legend.performClick().assertIsOn()
        compose.onNodeWithText("Нет данных о скорости").assertIsDisplayed()
        saveScreenshot("stage3b-legend-light")
        legend.performClick().assertIsOff()
        val segments = bindings.map { binding -> second.regions.single { it.id == binding.regionId } }
        // A segment which only shares the auditorium ID has no indicator at its own label point.
        for (segment in segments.filter { it.id != anchor.region.id }) {
            tapRoom(second, segment)
            compose.onNodeWithText("Помещение №6").assertIsDisplayed()
            compose.onNode(hasText(wifiMetric) and hasAnyAncestor(hasTestTag("auditorium_card")))
                .performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription("Закрыть").performScrollTo().performClick()
            compose.onNodeWithTag("floor_plan").performTouchInput {
                swipe(center, center + Offset(0f, height * 0.3f))
            }
        }
        tapRoom(second, anchor.region)
        compose.onNodeWithText("Помещение №6").assertIsDisplayed()
        saveScreenshot("stage3b-multipart-selected")
        floor(3).performClick()
        val third = plans.single { it.key.floor == 3 }
        val unbound = third.regions.single { it.id == "str20-f3-2rq" }
        check(state.directory.mappings.none { it.regionId == unbound.id })
        tapRoom(third, unbound)
        compose.onNodeWithText("Помещение без номера").assertIsDisplayed()
        compose.onNodeWithText("Вне зоны мониторинга").assertIsDisplayed()
        compose.onNodeWithText("Измерить скорость").assertDoesNotExist()
        saveScreenshot("stage3b-unbound-selected")
        compose.onNodeWithText(measurementTabLabel).performClick()
        compose.onNodeWithText("Измерение скорости").assertIsDisplayed()
        compose.onNodeWithText("Аудитория для нового замера: Помещение без номера").assertIsDisplayed()
        assertEquals(0, requests.size)
    }

    @Test
    fun realDemoMobileAndLegendAtLargeFontSize() {
        val requests = ConcurrentLinkedQueue<String>()
        val plans = openRealDemoMap(dark = true, requests = requests, compact = true)
        networkTab("Мобильная сеть").performClick()
        floor(2).performClick()
        operatorControl().performClick()
        operatorOption("Все операторы").assertIsSelected()
        operatorOption("Демо-оператор А").performClick()
        assertEquals("Демо-оператор А", heatmap.uiState.value.selectedOperator)
        floor(2).assertIsSelected()
        val map = compose.onNodeWithTag("floor_plan")
        val overviewBounds = map.fetchSemanticsNode().boundsInRoot
        val outline = DarkColorScheme.outline.toArgb()
        val overviewHasWalls = map.captureToImage().asAndroidBitmap().let {
            try { it.containsColor(outline) } finally { it.recycle() }
        }
        saveScreenshot("stage3b-compact-mobile-operator-overview")
        check(overviewHasWalls) { "Floor 2 must show its plan in the initial camera" }

        zoomDemoMap()
        val zoomedBounds = map.fetchSemanticsNode().boundsInRoot
        val zoomedHasWalls = map.captureToImage().asAndroidBitmap().let {
            try { it.containsColor(outline) } finally { it.recycle() }
        }
        check(overviewBounds == zoomedBounds) { "Pinch must not resize the map viewport" }
        android.util.Log.i(
            "CompactFloor2Camera",
            "viewport=${overviewBounds.size} overviewHasWalls=$overviewHasWalls zoomedHasWalls=$zoomedHasWalls"
        )
        saveScreenshot("stage3b-compact-mobile-operator-after-pinch")
        val legend = compose.onNodeWithContentDescription("Легенда качества сети")
        legend.performClick().assertIsOn()
        compose.onNodeWithText("Нет данных о скорости").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Приблизьте карту, чтобы увидеть подробные индикаторы").performScrollTo().assertIsDisplayed()
        saveScreenshot("stage3b-compact-legend")
        legend.performScrollTo().performClick().assertIsOff()
        floor(4).performClick().assertIsSelected()
        assertFloorSwitcherAboveMap(1..4)
        floor(1).assertIsDisplayed().performClick().assertIsSelected()
        val first = plans.single { it.key.floor == 1 }
        val focus = floorQualityAnchors(first, heatmap.uiState.value.directory.mappings).minBy {
            (it.position - first.displayBounds.center).getDistanceSquared()
        }
        repeat(3) {
            compose.onNodeWithTag("floor_plan").performTouchInput {
                val transform = requireNotNull(FloorPlanTransform.fit(
                    first.displayBounds, Size(width.toFloat(), height.toFloat()), 24.dp.toPx()
                ))
                val point = transform.toScreen(focus.position, 1f, Offset.Zero)
                val span = minOf(width * 0.30f, point.x * 0.85f, (width - point.x) * 0.85f)
                pinch(
                    point - Offset(span / 2.8f, 0f), point - Offset(span, 0f),
                    point + Offset(span / 2.8f, 0f), point + Offset(span, 0f)
                )
            }
        }
        saveScreenshot("stage3b-compact-max-detail")
        assertEquals(0, requests.size)
    }

    private fun captureRealPlanComparison(dark: Boolean) {
        val requests = ConcurrentLinkedQueue<String>()
        val plans = openRealDemoMap(dark, requests)
        val theme = if (dark) "dark" else "light"
        val captureFrames = InstrumentationRegistry.getArguments().getString("captureFrames") == "true"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val map = compose.onNodeWithTag("floor_plan")
        for (plan in plans.sortedBy { it.key.floor }) {
            val number = plan.key.floor
            floor(number).performClick().assertIsSelected()
            val name = "stage3b-$theme-floor-$number"
            verifyOverviewIndicatorCoverage(plan, theme)
            saveScreenshot("$name-overview")
            val focusRegion = plan.regions.filter { it.type == "room" && it.verified && it.number != null }
                .minBy { (it.labelPosition - plan.displayBounds.center).getDistanceSquared() }
            if (captureFrames) frameStats(reset = true)
            map.performTouchInput {
                val transform = requireNotNull(FloorPlanTransform.fit(
                    plan.displayBounds, Size(width.toFloat(), height.toFloat()), 24.dp.toPx()
                ))
                val focus = transform.toScreen(focusRegion.labelPosition, 1f, Offset.Zero)
                val room = minOf(width * 0.12f, focus.x * 0.75f, (width - focus.x) * 0.75f)
                pinch(
                    focus - Offset(room, 0f), center - Offset(room * 2.7f, 0f),
                    focus + Offset(room, 0f), center + Offset(room * 2.7f, 0f), 600L
                )
            }
            saveScreenshot("$name-mid")
            repeat(2) { zoomDemoMap() }
            map.performTouchInput {
                swipe(Offset(width * 0.50f, height * 0.50f), Offset(width * 0.43f, height * 0.56f), 360L)
            }
            compose.waitForIdle()
            if (captureFrames) File(context.filesDir, "$name-frames.txt").writeText(frameStats())
            saveScreenshot("$name-max")
        }
        assertEquals(0, requests.size)
    }

    private fun verifyOverviewIndicatorCoverage(plan: FloorPlan, theme: String) {
        assertFloorSwitcherAboveMap(1..4)
        val viewport = compose.onNodeWithTag("floor_plan").fetchSemanticsNode().boundsInRoot.size
        val density = compose.density
        val transform = requireNotNull(FloorPlanTransform.fit(plan.displayBounds, viewport, with(density) { 24.dp.toPx() }))
        val scale = transform.horizontalLength(1f, 1f)
        val floor = heatmap.uiState.value.forPlan(plan)
        val markers = floorQualityAnchors(plan, floor.directory.mappings).withQuality(floor.wifi.data.orEmpty())
        val sizes = NetworkQuality.entries.associateWith {
            listOf(qualityIndicatorPixelSize(density, QualityIndicatorStyle.OVERVIEW, it))
        }
        val margin = with(density) { 1.5.dp.toPx() }
        val leftWing = plan.displayBounds.left + plan.displayBounds.width / 4f
        val occupied = DrawingBounds(markers.size)
        var outside = 0
        var noSpace = 0
        var leftVisible = 0
        val visible = IntArray(NetworkQuality.entries.size)
        for ((anchor, quality) in markers) {
            val center = transform.toScreen(anchor.position, 1f, Offset.Zero)
            val qualitySizes = sizes.getValue(quality)
            when (selectQualityIndicatorSize(anchor, center, scale, null, viewport, margin, qualitySizes, occupied)) {
                INDICATOR_OUTSIDE_VIEWPORT -> outside++
                INDICATOR_NO_SPACE -> noSpace++
                else -> {
                    val size = qualitySizes.single()
                    val topLeft = qualityIndicatorTopLeft(center, size, null)
                    val bounds = Rect(topLeft, size)
                    occupied.add(bounds.left, bounds.top, bounds.right, bounds.bottom)
                    visible[quality.ordinal]++
                    if (anchor.position.x < leftWing) leftVisible++
                }
            }
        }
        assertEquals(markers.size, visible.sum() + outside + noSpace)
        check(visible.all { it > 0 })
        android.util.Log.i(
            "FinalIndicatorCoverage",
            "theme=$theme floor=${plan.key.floor} models=${markers.size} visible=${visible.sum()} " +
                "categories=${visible.joinToString(",")} outside=$outside noSpace=$noSpace " +
                "leftQuarterVisible=$leftVisible viewport=$viewport"
        )
    }

    private fun assertFloorSwitcherAboveMap(numbers: IntRange) {
        val map = compose.onNodeWithTag("floor_plan").fetchSemanticsNode().boundsInRoot
        val switcher = compose.onNodeWithTag("floor_switcher").fetchSemanticsNode().boundsInRoot
        val buttons = numbers.map { number ->
            val node = floor(number).assertIsDisplayed()
            val target = node.getUnclippedBoundsInRoot()
            check(target.right - target.left >= 48.dp && target.bottom - target.top >= 48.dp)
            node.fetchSemanticsNode().boundsInRoot
        }
        check(switcher.bottom <= map.top)
        check(buttons.zipWithNext().all { (left, right) -> left.right <= right.left && left.top == right.top })
    }

    @Test
    fun bothIndicatorStylesPreserveFourQualityShapesInBothThemes() {
        for (palette in listOf(LightSignalColors.heatmap, DarkSignalColors.heatmap)) {
            val images = QualityIndicatorImages(Density(2f), palette)
            for (style in QualityIndicatorStyle.entries) {
                val index = style.ordinal
                for ((quality, color) in listOf(
                    NetworkQuality.HIGH to palette.high, NetworkQuality.MEDIUM to palette.medium,
                    NetworkQuality.LOW to palette.low
                )) {
                    val bitmap = images[index, quality].asAndroidBitmap()
                    if (style == QualityIndicatorStyle.OVERVIEW) {
                        assertEquals(quality.activeBars, colorRuns(bitmap, color.toArgb()))
                        assertEquals(bitmap.height, (0 until bitmap.height).count { y ->
                            (0 until bitmap.width).any { x -> bitmap.getPixel(x, y) == color.toArgb() }
                        })
                        continue
                    }
                    val filled = (0..2).count { bar ->
                        val x = (bitmap.width * (1.5f + 5.5f * bar) / 14f).toInt()
                        val y = (bitmap.height * (1f - (bar + 1) / 6f)).toInt()
                        bitmap.getPixel(x, y) == color.toArgb()
                    }
                    assertEquals(quality.activeBars, filled)
                }
                val noData = images[index, NetworkQuality.NO_DATA].asAndroidBitmap()
                if (style == QualityIndicatorStyle.OVERVIEW) {
                    assertEquals(1, colorRuns(noData, palette.neutral.toArgb()))
                    val low = images[index, NetworkQuality.LOW].asAndroidBitmap()
                    check(noData.width > low.width && noData.height < low.height)
                    continue
                }
                val high = images[index, NetworkQuality.HIGH].asAndroidBitmap()
                val gapX = (noData.width * 0.30f).toInt()
                assertTrue((0 until noData.height).any {
                    android.graphics.Color.alpha(noData.getPixel(gapX, it)) > 0 &&
                        android.graphics.Color.alpha(high.getPixel(gapX, it)) == 0
                })
            }
        }
    }

    private fun colorRuns(bitmap: Bitmap, color: Int): Int {
        val y = bitmap.height / 2
        return (0 until bitmap.width).count { x ->
            bitmap.getPixel(x, y) == color && (x == 0 || bitmap.getPixel(x - 1, y) != color)
        }
    }

    private fun openRealDemoMap(
        dark: Boolean,
        requests: ConcurrentLinkedQueue<String>,
        compact: Boolean = false
    ): List<FloorPlan> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val plans = runBlocking {
            val catalog = FloorMapLoader.loadCatalog(context)
            check(catalog.errors.isEmpty())
            catalog.plans.values.toList()
        }
        assertEquals(setOf(1, 2, 3, 4), plans.map { it.key.floor }.toSet())
        setScreen(
            emptyList(), plans = { plans }, api = multifloorApi(requests), dark = dark, compact = compact,
            appMode = AppModeStore(read = { AppMode.DEMO.name }),
            demoSource = DemoHeatmapSource {
                context.assets.open("demo_auditoriums.tsv").bufferedReader().use { it.readText() }
            }
        )
        waitForDirectory()
        compose.onNodeWithText("Демо-режим. Синтетические данные").assertIsDisplayed()
        return plans
    }

    private fun frameStats(reset: Boolean = false): String {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val packageName = instrumentation.targetContext.packageName
        val action = if (reset) "reset" else "framestats"
        return ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand("dumpsys gfxinfo $packageName $action")
        ).bufferedReader().use { it.readText() }
    }

    @Test
    fun allNavigationTabsInLightTheme() = verifyNavigationTabs("light")

    @Test
    fun allNavigationTabsInDarkTheme() = verifyNavigationTabs("dark", dark = true)

    @Test
    fun allNavigationTabsFitAt320DpWithLargeText() = verifyNavigationTabs("compact", dark = true, compact = true)

    private fun verifyNavigationTabs(variant: String, dark: Boolean = false, compact: Boolean = false) {
        val arguments = InstrumentationRegistry.getArguments()
        val systemMatrix = arguments.getString("navigationMatrix")
        setScreen(
            emptyList(), dark = dark, compact = compact, showSettings = true,
            useSystemFontScale = systemMatrix != null
        )
        val tabs = listOf(
            Triple("Карта", "Карта сети", "map"),
            Triple(measurementTabLabel, "Измерение скорости", "measurement"),
            Triple("Статистика", "История пока пуста", "statistics"),
            Triple("Настройки", "Режим работы", "settings")
        )
        val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        val expectCompact = if (systemMatrix == null) compact else {
            compose.onAllNodes(tabRole and hasContentDescription(tabs.first().first))
                .fetchSemanticsNodes().isNotEmpty()
        }
        if (systemMatrix != null) {
            println("Navigation matrix $systemMatrix $variant: compact=$expectCompact")
        }
        fun tabWithLabel(label: String) = compose.onNode(
            tabRole and hasClickAction() and
                (if (expectCompact) hasContentDescription(label) else hasText(label))
        )
        for ((label, title, screen) in tabs + tabs.first()) {
            val tab = tabWithLabel(label)
            tab.assertIsDisplayed().performClick().assertIsSelected()
            tabs.filter { it.first != label }.forEach { tabWithLabel(it.first).assertIsNotSelected() }
            compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(title).assertIsDisplayed()
            val bounds = tab.getUnclippedBoundsInRoot()
            check(bounds.right - bounds.left >= 48.dp && bounds.bottom - bounds.top >= 48.dp) {
                "$label touch bounds: $bounds"
            }
            val icons = compose.onAllNodes(hasTestTag("main_navigation_icon"), useUnmergedTree = true)
            icons.assertCountEquals(tabs.size)
            val iconTops = tabs.indices.map { icons[it].getUnclippedBoundsInRoot().top }
            check(iconTops.distinct().size == 1) { "Navigation icons are misaligned: $iconTops" }
            if (systemMatrix == null || screen == "map") {
                saveScreenshot("navigation-${systemMatrix?.let { "$it-" }.orEmpty()}$variant-$screen")
            }
            if (expectCompact) {
                val config = tab.fetchSemanticsNode().config
                check(!config.contains(SemanticsActions.GetTextLayoutResult))
                check(!config.contains(SemanticsProperties.Text))
                continue
            }
            val textLayout = mutableListOf<TextLayoutResult>()
            tab.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(textLayout) }
            val layout = textLayout.single()
            val labelLength = layout.layoutInput.text.length
            val glyphsFit = (0 until labelLength).all {
                val glyph = layout.getBoundingBox(it)
                glyph.left >= -1f && glyph.right <= layout.size.width + 1f
            }
            check(layout.lineCount == 1 && !layout.didOverflowHeight && glyphsFit &&
                layout.getLineEnd(0, visibleEnd = true) == labelLength
            ) {
                    "$label is clipped in $variant: size=${layout.size}, lines=${layout.lineCount}, " +
                        "heightOverflow=${layout.didOverflowHeight}, widthOverflow=${layout.didOverflowWidth}, " +
                        "glyphsFit=$glyphsFit, visibleEnd=${layout.getLineEnd(0, visibleEnd = true)}"
            }
        }
    }

    @Test
    fun confirmedCatalogAndLocalBackendInLightTheme() = verifyConfirmedCatalog(dark = false)

    @Test
    fun confirmedCatalogAndLocalBackendInDarkTheme() = verifyConfirmedCatalog(dark = true)

    private fun verifyConfirmedCatalog(dark: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val baseUrl = BuildConfig.LIVE_SIGNAL_MAP_BASE_URL
        assumeTrue(
            InstrumentationRegistry.getArguments().getString("confirmedFloorBackend") == "true" &&
                BuildConfig.APPLICATION_ID.endsWith(".e2e") && baseUrl == "http://10.0.2.2:58081/"
        )
        val requests = ConcurrentLinkedQueue<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(chain.request().url.encodedPath)
            chain.proceed(chain.request())
        }.build()
        val retrofit = Retrofit.Builder().baseUrl(baseUrl).client(client)
            .addConverterFactory(GsonConverterFactory.create()).build()
        val api = retrofit.create(ApiService::class.java)
        val plans = runBlocking {
            val catalog = FloorMapLoader.loadCatalog(instrumentation.targetContext)
            check(catalog.errors.isEmpty())
            catalog.plans.values.toList()
        }
        val second = plans.single { it.key.floor == 2 }
        val third = plans.single { it.key.floor == 3 }
        val segments = second.regions.filter { it.number == "№6" }
        assertEquals(3, segments.size)
        val bindings = runBlocking { api.getAuditoriumMapRegions() }
        val segmentBindings = bindings.filter { binding -> segments.any { it.id == binding.regionId } }
        assertEquals(3, segmentBindings.size)
        val auditoriumId = segmentBindings.map { it.auditoriumId }.distinct().single()
        val result = CompletableDeferred<SpeedTestResult>()
        setScreen(emptyList(), plans = { plans }, api = api, dark = dark, measure = { result.await() },
            measurementTransport = NetworkTransport.CELLULAR,
            history = listOf(sampleMeasurement().copy(id = "confirmed-history", auditoriumId = auditoriumId)))
        waitForDirectory()
        val state = heatmap.uiState.value
        assertEquals(segments.map { it.id }.toSet(), segmentBindings.map { it.regionId }.toSet())
        val anchor = floorQualityAnchors(second, segmentBindings)
        assertEquals(auditoriumId, anchor.single().auditoriumId)
        val wifi = (state.wifi as HeatmapLayerState.Loaded).data
        val mobile = state.forPlan(second).mobile.data.orEmpty()
        assertEquals(1, anchor.withQuality(wifi).size)
        assertEquals(1, anchor.withQuality(mobile).size)
        check(anchor.withQuality(wifi).single().quality.activeBars > 0)
        check(anchor.withQuality(mobile).single().quality.activeBars > 0)
        val theme = if (dark) "dark" else "light"
        val initialRequests = requests.toList()
        for (number in 1..4) {
            floor(number).performClick().assertIsSelected()
            compose.onNodeWithText("Стромынка, 20 • $number этаж").assertIsDisplayed()
            saveScreenshot("confirmed-$theme-floor-$number")
        }
        floor(3).performClick()
        tapRoom(third, third.regions.single { it.id == "str20-f3-2rq" })
        compose.onNodeWithText("Помещение без номера").assertIsDisplayed()
        saveScreenshot("confirmed-$theme-unnamed")
        floor(2).performClick()
        for (region in segments.take(2)) {
            tapRoom(second, region)
            compose.onNodeWithText("Помещение №6").assertIsDisplayed()
            cardText("Замеров: 3").performScrollTo().assertIsDisplayed()
            networkTab("Мобильная сеть", card = true).performScrollTo().performClick()
            cardText("Замеров: 3").performScrollTo().assertIsDisplayed()
            networkTab("Wi-Fi", card = true).performScrollTo().performClick()
            compose.onNodeWithContentDescription("Закрыть").performScrollTo().performClick()
            compose.onNodeWithTag("floor_plan").performTouchInput {
                swipe(center, center + Offset(0f, height * 0.18f))
            }
        }
        tapRoom(second, segments.first())
        saveScreenshot("confirmed-$theme-wifi")
        networkTab("Мобильная сеть").performClick()
        compose.onNodeWithText("Synthetic").assertDoesNotExist()
        compose.runOnIdle { heatmap.selectOperator("Synthetic") }
        cardText("Synthetic").performScrollTo().assertIsDisplayed()
        saveScreenshot("confirmed-$theme-mobile")
        compose.onNodeWithText("Измерить скорость").performClick()
        selectedRoom("№6 (Стромынка, 20 • 2 этаж)")
        instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName,
            Manifest.permission.ACCESS_COARSE_LOCATION)
        instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName,
            Manifest.permission.ACCESS_FINE_LOCATION)
        compose.onNodeWithText("Начать измерение").performClick()
        compose.onNodeWithText("Выполняется измерение…").assertIsDisplayed()
        compose.onNodeWithText("Карта").performClick()
        floor(4).performClick()
        result.complete(SpeedTestResult(120.0, 40.0, null))
        compose.waitUntil(5_000) { measurement.speedTestState.value is SpeedTestState.Success }
        val saved = runBlocking { database.measurementDao().observeAll().first().single { it.id != "confirmed-history" } }
        assertEquals(auditoriumId, saved.auditoriumId)
        openHistory()
        val historyRow = hasText("Аудитория: №6 (Стромынка, 20 • 2 этаж)")
        compose.onNodeWithTag("statistics_list").performScrollToNode(historyRow)
        compose.onAllNodesWithText("Аудитория: №6 (Стромынка, 20 • 2 этаж)").fetchSemanticsNodes()
            .also { check(it.isNotEmpty()) }
        compose.onNodeWithText("Карта").performClick()
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent(content = screenContent) }
        floor(4).assertIsSelected()
        assertEquals(initialRequests, requests.toList())

        runBlocking {
            val synchronizer = MeasurementSynchronizer(
                database.measurementSyncDao(),
                MeasurementSender(retrofit.create(MeasurementApi::class.java)) { "b3ce3150-e351-4938-8edc-a56a47195671" },
                MeasurementServerQuota()
            )
            synchronizer.drain()
            val sent = database.measurementDao().observeAll().first().single { it.id == saved.id }
            assertEquals(MeasurementSyncStatus.SYNCED, sent.syncStatus)
            assertEquals(MeasurementMappingStatus.MAPPED, sent.serverMappingStatus)
            assertEquals(auditoriumId, sent.auditoriumId)
            android.util.Log.i("ConfirmedFloorE2E", "theme=$theme measurement=" + sent.id + " auditoriumId=$auditoriumId")
        }
        assertEquals(initialRequests + "/api/v2/measurements/mobile", requests.toList())
    }

    @Test
    fun multifloorDistinguishesMissingBindingsFromNetworkFailureAndEmptyMeasurements() {
        val plans = demoPlans()
        setScreen(emptyList(), plans = { plans },
            api = multifloorApi(ConcurrentLinkedQueue(), withoutSecondBinding = true, failMobile = true))
        compose.waitUntil(5_000) {
            val state = heatmap.uiState.value
            state.directory is AuditoriumDirectoryState.Loaded &&
                state.wifi is HeatmapLayerState.Loaded && state.mobile is HeatmapLayerState.Failed
        }
        floor(2).performClick()
        compose.onNodeWithText("На этом этаже нет помещений в зоне мониторинга").assertIsDisplayed()
        compose.onNodeWithText("На этом этаже недостаточно данных за выбранный период").assertDoesNotExist()
        networkTab("Мобильная сеть").performClick()
        compose.onNodeWithText("Не удалось загрузить измерения").assertIsDisplayed()
        floor(3).performClick()
        compose.onNodeWithText("На этом этаже нет помещений в зоне мониторинга").assertDoesNotExist()
        compose.onNodeWithText("Не удалось загрузить измерения").assertIsDisplayed()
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
            useSystemFontScale = compose.activity.resources.configuration.fontScale == 1.6f,
            onRetry = { retries++ }
        )
        openHistory()
        val list = compose.onNodeWithTag("statistics_list")
        list.performScrollToNode(hasText("Для этого показателя нет результатов"))
        compose.onNodeWithText("Для этого показателя нет результатов").assertIsDisplayed()
        val locale = InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration.locales[0]
        val longValue = "${formatMeasurementValue(sampleMeasurement().downloadSpeed, locale)} Мбит/с"
        list.performScrollToNode(hasText(longValue))
        compose.onNodeWithText(longValue).assertIsDisplayed()
        list.performScrollToNode(hasText("Повторить отправку"))
        val retry = compose.onNodeWithText("Повторить отправку")
        val target = retry.getUnclippedBoundsInRoot()
        with(compose.density) { check((target.bottom - target.top).roundToPx() >= 48.dp.roundToPx()) }
        retry.performClick()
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
                    onStart = { restarts++ }, onCancel = { cancellations++ },
                    onNewMeasurement = { state.value = SpeedTestState.Idle }
                )
            }
        }
        compose.onNodeWithText("Выполняется измерение…").assertIsDisplayed()
        val progress = compose.onNodeWithTag("measurement_progress").fetchSemanticsNode()
        assertEquals(ProgressBarRangeInfo.Indeterminate, progress.config[SemanticsProperties.ProgressBarRangeInfo])
        compose.onNodeWithText("Отмена").performClick()
        assertEquals(1, cancellations)

        compose.runOnIdle { state.value = SpeedTestState.Saving }
        compose.onNodeWithText("Сохраняем измерение…").assertIsDisplayed()
        compose.onNodeWithText("Отмена").assertDoesNotExist()
        compose.onNodeWithText("Начать измерение").assertDoesNotExist()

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
        compose.onNodeWithText("Сохранено на устройстве").assertIsDisplayed()
        compose.onNodeWithText("Отправлено").assertIsDisplayed()
        compose.onNodeWithText("Повторить измерение").performClick()
        assertEquals(2, restarts)
    }

    @Test
    fun measurementRedesignInLightTheme() = verifyMeasurementRedesign(dark = false)

    @Test
    fun measurementRedesignInDarkTheme() = verifyMeasurementRedesign(dark = true)

    @Test
    fun measurementRedesignAt320DpAndLargeText() = verifyMeasurementRedesign(dark = true, compact = true)

    @Test
    fun measurementRedesignAt320DpAndLargeTextInLightTheme() = verifyMeasurementRedesign(dark = false, compact = true)

    private fun verifyMeasurementRedesign(dark: Boolean, compact: Boolean = false) {
        val gate = CompletableDeferred<SpeedTestResult>()
        val location = CompletableDeferred<CampusLocationCheck>()
        val cancelled = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val transport = if (dark) NetworkTransport.CELLULAR else NetworkTransport.WIFI
        val theme = if (dark) "dark" else "light"
        val variant = if (compact) "compact-$theme" else theme
        setScreen(
            mappings = listOf(AuditoriumMapRegionDto(42L, "STR20-F1-185", "room-a")),
            dark = dark, compact = compact, measurementTransport = transport,
            useSystemFontScale = compact && compose.activity.resources.configuration.fontScale == 1.6f,
            checkLocation = { location.await() },
            measure = {
                when (calls.incrementAndGet()) {
                    1 -> gate.await()
                    2 -> gate.await()
                    3 -> try { awaitCancellation() } finally { cancelled.complete(Unit) }
                    else -> error("Offline fixture failure")
                }
            }
        )
        grantMeasurementLocation()
        selectRegion(left = true)
        compose.onNodeWithText("Измерить скорость").performClick()
        selectedRoom("185")
        val selectedNetwork = if (dark) "Мобильная сеть" else "Wi-Fi"
        val network = compose.onNode(hasText(selectedNetwork) and hasClickAction() and
            hasAnyAncestor(hasTestTag("measurement_network_selector"))).assertIsSelected()
        val networkTarget = network.getUnclippedBoundsInRoot()
        check(networkTarget.right - networkTarget.left >= 48.dp && networkTarget.bottom - networkTarget.top >= 48.dp)
        assertEquals(0, calls.get())
        saveScreenshot("stage4-$variant-ready")
        val start = compose.onNode(hasText("Начать измерение") and hasClickAction()).performScrollTo().assertIsDisplayed()
        val startTarget = start.getUnclippedBoundsInRoot()
        with(compose.density) {
            check((startTarget.bottom - startTarget.top).roundToPx() >= 48.dp.roundToPx()) { "Start target: $startTarget" }
        }
        start.performClick()
        compose.onNodeWithText("Проверяем местоположение…").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Начать измерение").assertDoesNotExist()
        location.complete(CampusLocationCheck(CampusLocationStatus.INSIDE, null, Long.MAX_VALUE))
        compose.waitUntil(5_000) { calls.get() == 1 }
        compose.onNodeWithText("Выполняется измерение…").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("measurement_progress").assertIsDisplayed()
        saveScreenshot("stage4-$variant-running")
        gate.complete(SpeedTestResult(126.48, 34.18, 19.5))
        compose.waitUntil(5_000) { measurement.speedTestState.value is SpeedTestState.Success }
        val saved = runBlocking { database.measurementDao().observeAll().first().single() }
        assertEquals(42L, saved.auditoriumId)
        assertEquals(MeasurementSyncStatus.PENDING, saved.syncStatus)
        val result = compose.onNodeWithText("Результат измерения").performScrollTo().assertIsDisplayed()
        saveScreenshot("stage4-$variant-result")
        val locale = compose.activity.resources.configuration.locales[0]
        listOf(126.48, 34.18, 19.5).forEach { value ->
            compose.onNodeWithText(formatMeasurementValue(value, locale)).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Подключение: $selectedNetwork").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Сохранено на устройстве").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Ожидает отправки").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Отправлено").assertDoesNotExist()
        if (compact) saveScreenshot("stage4-$variant-result-saved")
        fun resultAction(label: String): androidx.compose.ui.test.SemanticsNodeInteraction {
            val action = compose.onNode(hasText(label) and hasClickAction()).performScrollTo().assertIsDisplayed()
            val bounds = action.getUnclippedBoundsInRoot()
            with(compose.density) {
                check((bounds.bottom - bounds.top).roundToPx() >= 48.dp.roundToPx())
                check((bounds.right - bounds.left).roundToPx() >= 48.dp.roundToPx())
            }
            return action
        }
        resultAction("Открыть статистику").performClick()
        compose.onNodeWithTag("statistics_list").assertIsDisplayed()
        compose.onNodeWithText(measurementTabLabel).performClick()
        result.assertExists()
        resultAction("Новое измерение").performClick()
        compose.waitUntil(5_000) { measurement.speedTestState.value == SpeedTestState.Idle }
        result.assertDoesNotExist()
        assertEquals(1, calls.get())
        assertEquals(saved, runBlocking { database.measurementDao().observeAll().first().single() })
        compose.onNodeWithText("Начать измерение").performScrollTo().performClick()
        compose.waitUntil(5_000) { calls.get() == 2 }
        compose.waitUntil(5_000) { measurement.speedTestState.value is SpeedTestState.Success }
        resultAction("Повторить измерение").performClick()
        compose.waitUntil(5_000) { calls.get() == 3 }
        compose.onNodeWithText("Повторить измерение").assertDoesNotExist()
        val cancel = compose.onNode(hasText("Отмена") and hasClickAction()).performScrollTo().assertIsDisplayed()
        val cancelTarget = cancel.getUnclippedBoundsInRoot()
        with(compose.density) {
            check((cancelTarget.bottom - cancelTarget.top).roundToPx() >= 48.dp.roundToPx()) { "Cancel target: $cancelTarget" }
        }
        cancel.performClick()
        compose.waitUntil(5_000) { cancelled.isCompleted && measurement.speedTestState.value == SpeedTestState.Idle }
        val history = runBlocking { database.measurementDao().observeAll().first() }
        assertEquals(2, history.size)
        check(saved in history)
        compose.onNodeWithText("Начать измерение").performScrollTo().performClick()
        compose.waitUntil(5_000) { measurement.speedTestState.value is SpeedTestState.Error }
        compose.onNodeWithText("Не удалось выполнить измерение").performScrollTo().assertIsDisplayed()
        saveScreenshot("stage4-$variant-error")
        compose.onNodeWithText("Повторить измерение").performScrollTo().assertIsDisplayed()
        resultAction("Новое измерение").performClick()
        compose.waitUntil(5_000) { measurement.speedTestState.value == SpeedTestState.Idle }
        compose.onNodeWithText("Начать измерение").performScrollTo().assertIsDisplayed()
        assertEquals(4, calls.get())
        assertEquals(history, runBlocking { database.measurementDao().observeAll().first() })
    }

    @Test
    fun repeatAndStartFromSettingsUseTheCurrentConnectionAfterNetworkSwitch() {
        val cellular = NetworkState(1, NetworkTransport.CELLULAR, true, true, false)
        val wifi = cellular.copy(networkId = 2, transport = NetworkTransport.WIFI, revision = 1)
        val network = MutableStateFlow(cellular)
        val calls = AtomicInteger()
        setScreen(
            mappings = emptyList(),
            networkOverride = network,
            measure = { SpeedTestResult(calls.incrementAndGet() * 10.0, 5.0, null) }
        )
        grantMeasurementLocation()
        compose.onNodeWithText(measurementTabLabel).performClick()

        fun startAndCheck(button: String, expectedCalls: Int, transport: NetworkTransport) {
            compose.onNodeWithText(button).performScrollTo().performClick()
            compose.waitUntil(5_000) {
                val result = measurement.speedTestState.value as? SpeedTestState.Success
                result?.result?.speedTest?.downloadMbps == expectedCalls * 10.0
            }
            val result = (measurement.speedTestState.value as SpeedTestState.Success).result
            assertEquals(transport, result.transport)
            assertEquals(expectedCalls, calls.get())
        }

        startAndCheck("Начать измерение", 1, NetworkTransport.CELLULAR)
        val firstResult = runBlocking { database.measurementDao().observeAll().first().single() }

        compose.onNodeWithText("Открыть статистику").performScrollTo().performClick()
        compose.runOnIdle { network.value = wifi }
        compose.onNodeWithText(measurementTabLabel).performClick()
        compose.onNodeWithText("Подключение: Мобильная сеть").performScrollTo().assertIsDisplayed()
        startAndCheck("Повторить измерение", 2, NetworkTransport.WIFI)

        compose.runOnIdle { network.value = cellular.copy(revision = 2) }
        compose.onNodeWithText("Новое измерение").performScrollTo().performClick()
        compose.onNodeWithText("Начать измерение").performScrollTo().assertIsDisplayed()
        assertEquals(SpeedTestState.Idle, measurement.speedTestState.value)
        assertEquals(2, calls.get())
        startAndCheck("Начать измерение", 3, NetworkTransport.CELLULAR)

        val history = runBlocking { database.measurementDao().observeAll().first() }
        assertEquals(3, history.size)
        check(firstResult in history)
        assertEquals(1, history.count { it.networkType == "WIFI" })
        assertEquals(2, history.count { it.networkType == "MOBILE" })
    }

    @Test
    fun measurementQuotaWarningKeepsTheServiceIdle() {
        val calls = AtomicInteger()
        val quota = MLabMeasurementQuota(elapsedMillis = { 0L }, read = {
            (listOf(-1L, 0L) + List(40) { 0L }).joinToString(",")
        })
        setScreen(emptyList(), quota = quota, measure = {
            calls.incrementAndGet()
            error("Quota must block the service")
        })
        grantMeasurementLocation()
        compose.onNodeWithText(measurementTabLabel).performClick()
        compose.onNodeWithText("Начать измерение").performScrollTo().performClick()
        compose.waitUntil(5_000) { measurement.speedTestState.value is SpeedTestState.QuotaReached }
        compose.onNodeWithText("Исчерпан локальный лимит M-Lab", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Повторить измерение").performScrollTo().assertIsDisplayed()
        assertEquals(0, calls.get())
        assertEquals(0, runBlocking { database.measurementDao().observeAll().first().size })
    }

    @Test
    fun measurementKeepsVpnConsentAndLocalConfirmationInDemo() {
        val vpn = NetworkState(1, NetworkTransport.WIFI, true, true, true)
        val network = MutableStateFlow(vpn)
        val calls = AtomicInteger()
        setScreen(
            emptyList(), networkOverride = network, consent = MLabConsentStore(),
            appMode = AppModeStore(read = { AppMode.DEMO.name }),
            checkLocation = { CampusLocationCheck(CampusLocationStatus.OUTSIDE, null) },
            measure = { calls.incrementAndGet(); SpeedTestResult(80.0, 15.0, null) }
        )
        grantMeasurementLocation()
        compose.onNodeWithText(measurementTabLabel).performClick()
        compose.onNodeWithText("Демо-режим. Результат сохраняется только на устройстве.").assertIsDisplayed()
        val warning = "Отключите VPN перед измерением скорости"
        compose.onNodeWithText(warning).assertIsDisplayed()
        compose.onNodeWithText("Начать измерение").performScrollTo().performClick()
        compose.waitUntil(5_000) { measurement.speedTestState.value is SpeedTestState.Error }
        compose.onNodeWithText(warning).performScrollTo().assertIsDisplayed()
        assertEquals(0, calls.get())
        compose.runOnIdle { network.value = vpn.copy(isVpnActive = false) }
        compose.onNodeWithText("Повторить измерение").performScrollTo().performClick()
        compose.onNodeWithText("Измерение скорости с M-Lab").assertIsDisplayed()
        compose.onNodeWithText("Данные измерений, включая публичный IP-адрес", substring = true)
            .performScrollTo().assertIsDisplayed()
        assertEquals(0, calls.get())
        compose.onNodeWithText("Согласиться и начать измерение").performClick()
        compose.onNodeWithText("Вы вне территории корпуса").assertIsDisplayed()
        compose.onNodeWithText("Измерение будет сохранено в личной истории", substring = true).assertIsDisplayed()
        assertEquals(0, calls.get())
        compose.onNodeWithText("Продолжить измерение").performClick()
        compose.waitUntil(5_000) { measurement.speedTestState.value is SpeedTestState.Success }
        compose.onNodeWithText("Сохранено на устройстве").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Только на устройстве").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Ожидает отправки").assertDoesNotExist()
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, runBlocking { database.measurementDao().observeAll().first().single().syncStatus })
        assertEquals(1, calls.get())
    }

    private fun grantMeasurementLocation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext.packageName
        instrumentation.uiAutomation.grantRuntimePermission(target, Manifest.permission.ACCESS_COARSE_LOCATION)
        instrumentation.uiAutomation.grantRuntimePermission(target, Manifest.permission.ACCESS_FINE_LOCATION)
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
        compose.onNodeWithTag("floor_switcher").assertDoesNotExist()
        compose.onNodeWithText("Последние 30 дней").performClick()
        compose.onNodeWithText("Последние 7 дней").performClick()
        compose.onNodeWithText("Последние 7 дней").assertIsDisplayed()
        compose.onNodeWithContentDescription("Обновить тепловую карту").performClick()
        saveScreenshot("overview-$variant")
        selectMappedRoom(regions, auditorium)
        compose.onNodeWithText("Помещение 128").assertIsDisplayed()
        cardText("Медианные значения").assertIsDisplayed()
        cardText("Скорость скачивания").assertIsDisplayed()
        cardText("Скорость отдачи").assertIsDisplayed()
        cardText("Замеров: 3").assertIsDisplayed()
        val installations = cardText("Установок приложения: 2").assertIsDisplayed().getUnclippedBoundsInRoot()
        val viewport = compose.onNodeWithTag("auditorium_card_scroll").getUnclippedBoundsInRoot()
        check(installations.bottom <= viewport.bottom)
        saveScreenshot("stage3c-wifi-$variant")
        cardText("Показать уровень сигнала (RSSI)").performScrollTo().performClick()
        val rssi = formatMeasurementValue(-55.0, compose.activity.resources.configuration.locales[0])
        cardText("Медианный RSSI: $rssi дБм").performScrollTo().assertIsDisplayed()
        cardText("Скрыть уровень сигнала (RSSI)").performScrollTo().performClick()
        networkTab("Мобильная сеть", card = true).performScrollTo().performClick().assertIsSelected()
        networkTab("Мобильная сеть").assertIsSelected()
        cardText("Замеров: 3").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Нет данных") and hasAnyAncestor(hasTestTag("card_latency_value")))
            .performScrollTo().assertIsDisplayed()
        cardText("Помещение 128").performScrollTo()
        saveScreenshot("stage3c-mobile-$variant")
        saveScreenshot("map-$variant")
        compose.onNodeWithText("Измерить скорость").performClick()
        selectedRoom("128")
        compose.onNodeWithText("Начать измерение").assertIsDisplayed()
        check(measurement.speedTestState.value is SpeedTestState.Idle)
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
    fun statisticsChartAndHistoryAt320DpAndLargeText() = verifyStatistics(dark = true, compact = true)

    @Test
    fun statisticsEmptyHistoryLinksToMeasurement() {
        setScreen(emptyList())
        compose.onNode(hasText("Статистика") and hasClickAction()).performClick()
        compose.onNodeWithTag("statistics_list").performScrollToNode(hasText("История пока пуста"))
        compose.onNodeWithText("История пока пуста").assertIsDisplayed()
        compose.onNodeWithTag("statistics_chart").assertDoesNotExist()
        compose.onNodeWithText("Перейти к измерению").performClick()
        compose.onNodeWithText("Измерение скорости").assertIsDisplayed()
    }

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
        compose.onNodeWithText(measurementTabLabel).performClick()
        compose.onNodeWithText("Выполняется измерение…").assertIsDisplayed()
        compose.onNodeWithText("Статистика").performClick()
        result.complete(SpeedTestResult(120.0, 40.0, null))
        val summary = compose.onNodeWithText("Средняя скорость скачивания")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Средняя скорость скачивания").fetchSemanticsNodes().isNotEmpty() }
        summary.assertIsDisplayed()
        compose.onNode(hasText(measurementTabLabel) and hasClickAction()).performClick()
        compose.onNodeWithText("Повторить измерение").assertIsDisplayed()
    }

    private fun verifyStatistics(dark: Boolean, compact: Boolean = false) {
        val locale = if (dark) Locale.forLanguageTag("ru-RU") else Locale.US
        val now = System.currentTimeMillis()
        val rows = (0..5).map { i ->
            sampleMeasurement().copy(
                id = "stats-$i", downloadSpeed = 64.125 + i * (if (i % 2 == 0) 10 else 4),
                uploadSpeed = 24.5 + i, latencyMs = if (i % 2 == 0) 15.125 + i else null,
                syncStatus = when (i) {
                    5 -> MeasurementSyncStatus.FAILED
                    4 -> MeasurementSyncStatus.LOCAL_ONLY
                    3 -> MeasurementSyncStatus.PENDING
                    else -> MeasurementSyncStatus.SYNCED
                },
                syncFailure = if (i == 5 || i == 4) MeasurementSyncFailure.NETWORK_ERROR else null,
                createdAt = now - (8 - i) * (8 - i) * 60_000
            )
        }
        setScreen(mappings = listOf(AuditoriumMapRegionDto(3L, "STR20-F1-185", "room-a")),
            history = rows + rows.first().copy(id = "mobile", networkType = "MOBILE", latencyMs = null,
                downloadSpeed = 0.0, uploadSpeed = 0.0, createdAt = now - 2 * 86_400_000),
            dark = dark, compact = compact, systemLocale = locale,
            useSystemFontScale = compact && compose.activity.resources.configuration.fontScale == 1.6f)
        compose.onNode(hasText("Статистика") and hasClickAction()).performClick()
        val list = compose.onNodeWithTag("statistics_list")
        list.performScrollToNode(hasText("Средняя скорость скачивания"))
        compose.onNodeWithText("Средняя скорость скачивания").assertIsDisplayed()
        list.performScrollToNode(hasText("Измерений за период"))
        compose.onNodeWithText("6").assertIsDisplayed()
        list.performScrollToNode(hasText("Средняя задержка"))
        compose.onNodeWithText("Средняя задержка").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("statistics_chart"))
        compose.onNodeWithTag("statistics_chart").performTouchInput { click(center) }
        list.performScrollToNode(hasTestTag("selected_chart_point"))
        val selected = if (dark) "84,13 Мбит/с" else "84.13 Мбит/с"
        compose.onNodeWithText("Выбранная точка: $selected", substring = true).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("statistics_metric_selector"))
        compose.onNode(hasText("Отдача") and hasAnyAncestor(hasTestTag("statistics_metric_selector")))
            .performClick().assertIsSelected()
        list.performScrollToNode(hasText("Следующая"))
        compose.onNodeWithText("Следующая").performClick()
        val firstUpload = formatMeasurementValue(24.5, locale)
        list.performScrollToNode(hasText("Выбранная точка: $firstUpload Мбит/с", substring = true))
        compose.onNodeWithText("Выбранная точка: $firstUpload Мбит/с", substring = true).assertIsDisplayed()
        val meanUpload = formatMeasurementValue(27.0, locale)
        list.performScrollToNode(hasText("Среднее · $meanUpload Мбит/с"))
        compose.onNodeWithText("Среднее · $meanUpload Мбит/с").assertIsDisplayed()
        list.performScrollToNode(hasText("Расширенная статистика"))
        compose.onNodeWithText("Расширенная статистика").performClick()
        list.performScrollToNode(hasText("Дисперсия"))
        compose.onNodeWithText("Дисперсия").assertIsDisplayed()
        list.performScrollToNode(hasText("P90"))
        compose.onNodeWithText("P90").assertIsDisplayed()
        list.performScrollToNode(hasText("Свернуть расширенную статистику"))
        compose.onNodeWithText("Свернуть расширенную статистику").performClick()
        list.performScrollToNode(hasTestTag("statistics_history"))
        compose.onNodeWithText("История измерений").assertIsDisplayed()
        list.performScrollToNode(hasText("Повторить отправку"))
        compose.onNodeWithText("Повторить отправку").assertIsDisplayed()
        val local = hasAnyAncestor(hasTestTag("statistics_history_row_stats-4"))
        list.performScrollToNode(hasText("Только на устройстве") and local)
        compose.onNode(hasText("Только на устройстве") and local).assertIsDisplayed()
        compose.onNode(hasText("Повторить отправку") and local).assertDoesNotExist()
        list.performScrollToNode(hasText("Сохранено на устройстве, ожидает отправки"))
        compose.onNodeWithText("Сохранено на устройстве, ожидает отправки").assertIsDisplayed()
        list.performScrollToNode(hasText("Отправлено"))
        compose.onAllNodesWithText("Отправлено").fetchSemanticsNodes().also { check(it.isNotEmpty()) }
        list.performScrollToNode(hasText("Мобильная сеть"))
        compose.onNode(hasText("Мобильная сеть") and hasClickAction()).performClick()
        list.performScrollToNode(hasText("Выбранная точка: ${formatMeasurementValue(0.0, locale)} Мбит/с", substring = true))
        compose.onNodeWithText("Выбранная точка: ${formatMeasurementValue(0.0, locale)} Мбит/с", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Средняя задержка").assertDoesNotExist()
        list.performScrollToNode(hasText("Последние 30 дней"))
        compose.onNodeWithText("Последние 30 дней").performClick()
        compose.onNodeWithText("Последние 24 часа").performClick()
        compose.onNodeWithText("Последние 24 часа").assertIsDisplayed()
        list.performScrollToNode(hasText("Нет измерений по выбранным фильтрам"))
        compose.onNodeWithText("Нет измерений по выбранным фильтрам").assertIsDisplayed()
    }

    private fun openHistory() {
        compose.onNode(hasText("Статистика") and hasClickAction()).performClick()
        compose.onNodeWithTag("statistics_list").performScrollToNode(hasTestTag("statistics_history"))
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

    private fun saveScreenshot(name: String, window: Boolean = false) {
        if (InstrumentationRegistry.getArguments().getString("captureDesign") != "true") return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val compact = name.startsWith("multifloor-dark-compact") || name.startsWith("navigation-compact") ||
            name.startsWith("stage3a-compact") || name.startsWith("stage3b-compact") || name.startsWith("stage3c-compact") ||
            name.startsWith("stage4-compact")
        val node = if (compact) compose.onNodeWithTag("compact_viewport") else compose.onRoot()
        val image = if (window) checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            else node.captureToImage().asAndroidBitmap()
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

    private lateinit var screenContent: @Composable () -> Unit

    private fun setScreen(
        mappings: List<AuditoriumMapRegionDto>,
        plan: FloorPlan? = testPlan(),
        history: List<MeasurementEntity> = emptyList(),
        dark: Boolean = false,
        compact: Boolean = false,
        withAggregates: Boolean = false,
        onRetry: () -> Unit = {},
        measure: (suspend () -> SpeedTestResult)? = null,
        measurementTransport: NetworkTransport = NetworkTransport.WIFI,
        systemLocale: Locale? = null,
        plans: () -> List<FloorPlan> = { listOfNotNull(plan) },
        api: ApiService? = null,
        showSettings: Boolean = false,
        useSystemFontScale: Boolean = false,
        appMode: AppModeStore = AppModeStore(),
        demoSource: DemoHeatmapSource? = null,
        checkLocation: CampusLocationChecker = CampusLocationChecker {
            CampusLocationCheck(CampusLocationStatus.INSIDE, null, Long.MAX_VALUE)
        },
        quota: MLabMeasurementQuota = MLabMeasurementQuota(),
        consent: MLabConsentStore = MLabConsentStore(readVersion = { MLabConsentStore.CURRENT_NOTICE_VERSION }),
        networkOverride: MutableStateFlow<NetworkState>? = null
    ) {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).build()
        runBlocking { history.forEach { database.measurementDao().insert(it) } }
        heatmap = HeatmapViewModel(HeatmapRepository(api ?: object : ApiService {
            override suspend fun getWifiHeatmap(from: String, to: String): List<WifiHeatmapDto> =
                if (withAggregates) listOf(WifiHeatmapDto(3L, "128", "Стромынка", 66.625, 16.04, 16.125, -55.0, 3, 2)) else emptyList()
            override suspend fun getMobileHeatmap(from: String, to: String): List<MobileHeatmapDto> =
                if (withAggregates) listOf(MobileHeatmapDto(3L, "128", "Стромынка", null, 64.125, 13.375, null, 3, 2)) else emptyList()
            override suspend fun getAuditoriumMapRegions() = mappings
        }), appMode = appMode, demoSource = demoSource)
        val measurementNetwork = NetworkState(1, measurementTransport, true, true, false)
        val observedNetwork = networkOverride ?: MutableStateFlow(
            if (measure == null) NetworkState.DISCONNECTED else measurementNetwork
        )
        measurement = MeasurementViewModel(
            repository = MeasurementRepository(database.measurementDao()),
            speedTestService = object : SpeedTestService {
                override suspend fun measure(): SpeedTestResult = measure?.invoke() ?: error("Unexpected speed test")
            },
            networkMonitor = object : NetworkMonitor {
                override val networkState = observedNetwork
                override fun getCurrentState() = networkState.value
            },
            metadataSource = object : MeasurementMetadataSource {
                override suspend fun <T> withSession(
                    network: NetworkState,
                    operation: suspend (MeasurementMetadataSource.Session) -> T
                ): T = operation {
                    if (measurementTransport == NetworkTransport.CELLULAR) MeasurementMetadata(operator = "Confirmed E2E")
                    else MeasurementMetadata(bssid = "02:00:00:00:00:01")
                }
            },
            campusLocationChecker = checkLocation,
            enqueueMeasurementRetry = { onRetry() },
            appMode = appMode,
            mLabConsent = consent,
            mLabQuota = quota
        )
        compose.runOnUiThread {
            val transparent = android.graphics.Color.TRANSPARENT
            val barStyle = if (dark) SystemBarStyle.dark(transparent)
                else SystemBarStyle.light(transparent, transparent)
            compose.activity.enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        }
        screenContent = {
            LiveSignalMapTheme(darkTheme = dark) {
                val density = LocalDensity.current
                val configuration = android.content.res.Configuration(LocalConfiguration.current).apply {
                    if (systemLocale != null) setLocale(systemLocale)
                }
                CompositionLocalProvider(
                    LocalDensity provides if (useSystemFontScale) density
                        else Density(density.density, if (compact) 1.6f else 1f),
                    LocalConfiguration provides configuration
                ) {
                    Box(if (compact) Modifier.width(320.dp).testTag("compact_viewport") else Modifier) {
                        val network = observedNetwork.collectAsState().value
                        MainScreen(
                            plans(), heatmap, measurement,
                            network,
                            onModeSelected = if (showSettings) ({}) else null
                        )
                    }
                }
            }
        }
        compose.setContent(screenContent)
    }

    private fun demoPlans(): List<FloorPlan> =
        listOf(Size(960f, 600f), Size(640f, 900f), Size(1080f, 560f)).mapIndexed { i, size ->
            val floor = i + 1
            fun room(id: String, number: String?, x: Float, y: Float, w: Float, h: Float): FloorRegion {
                val left = x * size.width
                val top = y * size.height
                val right = (x + w) * size.width
                val bottom = (y + h) * size.height
                return FloorRegion(
                    "str20-f$floor-$id", number,
                    listOf(Offset(left, top), Offset(right, top), Offset(right, bottom), Offset(left, bottom)),
                    Offset((left + right) / 2, (top + bottom) / 2),
                    if (number == null) "corridor" else "room", true
                )
            }
            val regions = buildList {
                add(room("main", "201", 0.30f, 0.19f, 0.19f, 0.23f))
                add(room("corridor", null, 0.10f, 0.42f, 0.80f, 0.15f))
                for (j in 0..3) {
                    val x = 0.10f + j * 0.20f
                    if (j != 1) add(room("north-$j", (210 + j).toString(), x, 0.19f, 0.19f, 0.23f))
                    if (floor != 2 || j < 3) add(room("south-$j", (220 + j).toString(), x, 0.57f, 0.19f, 0.24f))
                }
            }
            FloorPlan(FloorPlanKey("str20", floor), FloorCoordinates(size.width, size.height, "px", "top-left"),
                Rect(0f, 0f, size.width, size.height), regions)
        }

    private fun multifloorApi(
        requests: ConcurrentLinkedQueue<String>,
        withoutSecondBinding: Boolean = false,
        failMobile: Boolean = false,
        mobileReadings: (() -> List<String>?)? = null
    ): ApiService {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            requests.add(path)
            val isMobile = path == "/api/v2/heatmap/mobile"
            val mobile = if (!isMobile) null else if (mobileReadings != null) mobileReadings() else {
                listOf(demoReading(11, 38, 4), demoReading(33, 107, 11),
                    demoReading(11, 12, 4, "Оператор А"), demoReading(33, 107, 6, "Оператор Б"),
                    demoReading(33, 54, 5, "Оператор В"))
            }
            val failed = isMobile && (failMobile || mobile == null)
            val roomIds = if (withoutSecondBinding) listOf(1, 3) else listOf(1, 2, 3)
            val payload = when (path) {
                "/api/auditoriums/map-regions" -> roomIds.joinToString(",", "[", "]") { floor ->
                    val id = floor * 11
                    """{"auditoriumId":$id,"roomCode":"F$floor-201","regionId":"str20-f$floor-main"}"""
                }
                "/api/v2/heatmap/wifi" -> listOf(demoReading(11, 64, 7), demoReading(33, 180, 9)).joinToString(",", "[", "]")
                "/api/v2/heatmap/mobile" -> mobile.orEmpty().joinToString(",", "[", "]")
                else -> error("Unexpected API request $path")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (failed) 503 else 200).message(if (failed) "Unavailable" else "OK")
                .body(payload.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return Retrofit.Builder().baseUrl("https://multifloor-tests.invalid/").client(client)
            .addConverterFactory(GsonConverterFactory.create()).build().create(ApiService::class.java)
    }

    private fun demoReading(id: Int, speed: Int, count: Int, operator: String? = null): String {
        val operatorField = if (operator == null) "" else ",\"operator\":\"$operator\""
        return """{"auditoriumId":$id,"auditoriumName":"201","building":"Стромынка, 20",
            "medianDownloadSpeed":$speed,"medianUploadSpeed":32,"medianLatencyMs":17,"measurementCount":$count,"installationCount":3$operatorField}"""
    }

    private fun floor(number: Int) = compose.onNodeWithContentDescription("$number этаж")

    private fun operatorControl() = compose.onNodeWithContentDescription("Мобильный оператор")

    private fun operatorOption(label: String) =
        compose.onNode(hasText(label) and hasClickAction() and !hasContentDescription("Мобильный оператор"))

    private fun selectOperatorThroughUi(label: String) {
        operatorControl().performClick()
        operatorOption(label).performClick()
    }

    private fun waitForDirectory() {
        compose.waitUntil(5_000) {
            val state = heatmap.uiState.value
            state.directory is AuditoriumDirectoryState.Loaded &&
                state.wifi is HeatmapLayerState.Loaded && state.mobile is HeatmapLayerState.Loaded
        }
    }

    private fun waitForRequests(requests: ConcurrentLinkedQueue<String>, count: Int) {
        compose.waitUntil(5_000) { requests.size >= count }
        waitForDirectory()
    }

    private fun tapDemoRoom(plan: FloorPlan) = tapRoom(plan, plan.regions.first())

    private fun tapRoom(plan: FloorPlan, region: FloorRegion) {
        compose.onNodeWithTag("floor_plan").performTouchInput {
            val transform = requireNotNull(FloorPlanTransform.fit(
                plan.displayBounds, Size(width.toFloat(), height.toFloat()), 24.dp.toPx()
            ))
            click(transform.toScreen(region.labelPosition, 1f, Offset.Zero))
        }
    }

    private fun zoomDemoMap(verticalFraction: Float = 0.5f) {
        compose.onNodeWithTag("floor_plan").performTouchInput {
            val focus = Offset(center.x, height * verticalFraction)
            pinch(focus - Offset(width * 0.12f, 0f), focus - Offset(width * 0.32f, 0f),
                focus + Offset(width * 0.12f, 0f), focus + Offset(width * 0.32f, 0f))
        }
    }

    private fun cardText(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("auditorium_card")))

    private fun networkTab(text: String, card: Boolean = false) = compose.onNode(
        hasText(text) and hasClickAction() and
            hasAnyAncestor(hasTestTag(if (card) "card_network_selector" else "map_network_selector"))
    )

    private fun cameraImage(): Bitmap {
        val image = compose.onNodeWithTag("floor_plan").captureToImage().asAndroidBitmap()
        return Bitmap.createBitmap(image, image.width / 4, image.height / 3, image.width / 2, image.height / 3)
            .also { image.recycle() }
    }

    private fun Bitmap.containsColor(color: Int): Boolean {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return color in pixels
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
