package com.livesignalmap.mobile.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class MeasurementFormattingTest {
    @Test
    fun roundsToTwoDecimalPlacesForEnglishLocale() {
        assertEquals("12.35", formatMeasurementValue(12.346, Locale.US))
        assertEquals("12.34", formatMeasurementValue(12.344, Locale.US))
    }

    @Test
    fun usesDecimalCommaForRussianLocale() {
        val locale = Locale.forLanguageTag("ru-RU")

        assertEquals("12,35", formatMeasurementValue(12.346, locale))
        assertEquals("12,35 мс", formatMeasurementLatency(12.346, locale))
    }

    @Test
    fun showsTwoDecimalPlacesForIntegersAndZero() {
        assertEquals("20.00", formatMeasurementValue(20.0, Locale.US))
        assertEquals("0.00", formatMeasurementValue(0.0, Locale.US))
        assertEquals("0.00 мс", formatMeasurementLatency(0.0, Locale.US))
    }

    @Test
    fun showsNoDataWhenLatencyIsMissing() {
        assertEquals("Нет данных", formatMeasurementLatency(null, Locale.US))
    }
}
