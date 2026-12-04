package com.livesignalmap.mobile.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.livesignalmap.mobile.data.local.AppDatabase
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.data.network.ApiService
import com.livesignalmap.mobile.data.repository.HeatmapRepository
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import com.livesignalmap.mobile.domain.service.NetworkMonitor
import com.livesignalmap.mobile.domain.service.SpeedTestService
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.min

@RunWith(AndroidJUnit4::class)
class AuditoriumNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var heatmap: HeatmapViewModel
    private lateinit var measurement: MeasurementViewModel

    @After
    fun cleanUp() {
        heatmap.viewModelScope.cancel()
        measurement.viewModelScope.cancel()
        database.close()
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

    private fun setScreen(mappings: List<AuditoriumMapRegionDto>) {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).build()
        heatmap = HeatmapViewModel(HeatmapRepository(object : ApiService {
            override suspend fun getWifiHeatmap(from: String, to: String): List<WifiHeatmapDto> = emptyList()
            override suspend fun getMobileHeatmap(from: String, to: String): List<MobileHeatmapDto> = emptyList()
            override suspend fun getAuditoriumMapRegions() = mappings
        }))
        measurement = MeasurementViewModel(
            repository = MeasurementRepository(database.measurementDao()),
            speedTestService = object : SpeedTestService {
                override suspend fun measure(): SpeedTestResult = error("Замер не должен запускаться")
            },
            networkMonitor = object : NetworkMonitor {
                override val networkState = MutableStateFlow(NetworkState.DISCONNECTED)
                override fun getCurrentState() = networkState.value
            },
            metadataSource = object : MeasurementMetadataSource {
                override suspend fun <T> withSession(
                    network: NetworkState,
                    operation: suspend (MeasurementMetadataSource.Session) -> T
                ): T = error("Чтение метаданных не требуется")
            },
            campusLocationChecker = { error("Запрос местоположения не требуется") }
        )
        compose.setContent {
            MaterialTheme {
                MainScreen(
                    listOf(region("room-a", "185", 0f), region("room-b", "127", 50f)),
                    heatmap,
                    measurement
                )
            }
        }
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
