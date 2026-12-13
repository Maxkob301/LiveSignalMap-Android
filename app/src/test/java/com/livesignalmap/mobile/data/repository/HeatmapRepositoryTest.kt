package com.livesignalmap.mobile.data.repository

import com.livesignalmap.mobile.data.network.ApiService
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.time.Instant
import java.util.concurrent.TimeUnit

class HeatmapRepositoryTest {
    private val interval = MeasurementPeriod.LAST_24_HOURS.endingAt(Instant.parse("2026-12-13T10:00:00Z"))

    @Test
    fun readsV2RoutesAndPreservesMediansAndCounts() = MockWebServer().use { server ->
        val repository = repository(server)
        server.enqueue(MockResponse().setBody("""
            [{"auditoriumId":42,"auditoriumName":"185","building":"STR20",
              "medianDownloadSpeed":0,"medianUploadSpeed":1.25,"medianLatencyMs":null,"medianRssi":null,
              "measurementCount":3000000000,"installationCount":3},
             {"auditoriumId":43,"auditoriumName":"186","building":"STR20",
              "medianDownloadSpeed":null,"medianUploadSpeed":null,"medianLatencyMs":12.5,"medianRssi":-65.5,
              "measurementCount":4,"installationCount":2}]
        """.trimIndent()))
        server.enqueue(MockResponse().setBody("""
            [{"auditoriumId":42,"auditoriumName":"185","building":"STR20","operator":null,
              "medianDownloadSpeed":100,"medianUploadSpeed":4.25,"medianLatencyMs":null,
              "measurementCount":10,"installationCount":4},
             {"auditoriumId":42,"auditoriumName":"185","building":"STR20","operator":"A",
              "medianDownloadSpeed":12,"medianUploadSpeed":null,"medianLatencyMs":5.5,
              "measurementCount":7,"installationCount":3}]
        """.trimIndent()))
        val wifi = runBlocking { repository.getWifiHeatmap(interval) }
        val mobile = runBlocking { repository.getMobileHeatmap(interval) }
        for (layer in listOf("wifi", "mobile")) {
            val request = requireNotNull(server.takeRequest(1, TimeUnit.SECONDS))
            val url = requireNotNull(request.requestUrl)
            assertEquals("GET", request.method)
            assertEquals("/api/v2/heatmap/$layer", url.encodedPath)
            assertEquals("2026-12-12T10:00:00", url.queryParameter("from"))
            assertEquals("2026-12-13T10:00:00", url.queryParameter("to"))
        }
        assertEquals(42L, wifi.first().auditoriumId)
        assertEquals("185", wifi.first().auditoriumName)
        assertEquals("STR20", wifi.first().building)
        assertEquals(0.0, wifi.first().medianDownloadSpeed)
        assertEquals(1.25, wifi.first().medianUploadSpeed)
        assertNull(wifi.first().medianLatencyMs)
        assertNull(wifi.first().medianRssi)
        assertEquals(3_000_000_000L, wifi.first().measurementCount)
        assertEquals(3L, wifi.first().installationCount)
        assertNull(wifi.last().medianDownloadSpeed)
        assertEquals(12.5, wifi.last().medianLatencyMs)
        assertEquals(-65.5, wifi.last().medianRssi)
        assertNull(mobile.first().operator)
        assertEquals(100.0, mobile.first().medianDownloadSpeed)
        assertNull(mobile.first().medianLatencyMs)
        assertEquals(10L, mobile.first().measurementCount)
        assertEquals(4L, mobile.first().installationCount)
        assertEquals("A", mobile.last().operator)
        assertEquals(12.0, mobile.last().medianDownloadSpeed)
        assertNull(mobile.last().medianUploadSpeed)
        assertEquals(5.5, mobile.last().medianLatencyMs)
    }

    @Test
    fun missingV2RouteDoesNotFallBackToV1() = MockWebServer().use { server ->
        val repository = repository(server)
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setBody("[]"))
        val error = assertThrows(HttpException::class.java) {
            runBlocking { repository.getMobileHeatmap(interval) }
        }
        assertEquals(404, error.code())
        assertEquals(1, server.requestCount)
    }

    private fun repository(server: MockWebServer): HeatmapRepository = HeatmapRepository(
        Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    )
}
