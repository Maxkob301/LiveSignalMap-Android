package com.livesignalmap.mobile.domain.exception

/**
 * Возникает при изменении отслеживаемых характеристик
 * сетевого подключения, нарушающем условия измерения.
 */
class NetworkChangedException : Exception(
    "Network connection changed during measurement"
)