package com.livesignalmap.mobile.ui.measurement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.domain.service.NetworkMonitor
import com.livesignalmap.mobile.domain.service.SpeedTestService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.logging.Logger
import com.livesignalmap.mobile.domain.model.MeasurementNetworkValidationResult
import com.livesignalmap.mobile.domain.model.LiveSignalMeasurementResult
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.validation.MeasurementNetworkValidator
import com.livesignalmap.mobile.domain.exception.MeasurementRateLimitedException
import com.livesignalmap.mobile.domain.exception.NetworkChangedException
import com.livesignalmap.mobile.domain.service.MeasurementNetworkGuard
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import kotlinx.coroutines.isActive
import java.time.Instant

class MeasurementViewModel(
    private val repository: MeasurementRepository,
    private val speedTestService: SpeedTestService,
    private val networkMonitor: NetworkMonitor,
    private val metadataSource: MeasurementMetadataSource,
    private val now: () -> Instant = Instant::now
) : ViewModel() {

    private val networkGuard = MeasurementNetworkGuard(
        networkMonitor = networkMonitor
    )
    private var measurementJob: Job? = null

    private val _speedTestState =
        MutableStateFlow<SpeedTestState>(SpeedTestState.Idle)

    val speedTestState: StateFlow<SpeedTestState> =
        _speedTestState.asStateFlow()

    val measurements: StateFlow<List<MeasurementEntity>> =
        repository.measurements.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun canRequestWifiMetadataPermission(): Boolean {
        val state = networkMonitor.getCurrentState()
        return state.transport == NetworkTransport.WIFI &&
            MeasurementNetworkValidator.validate(state) == MeasurementNetworkValidationResult.ALLOWED
    }

    fun startMeasurement(auditoriumId: Long? = null) {
        if (measurementJob?.isCompleted == false) return

        measurementJob = viewModelScope.launch(
            start = CoroutineStart.UNDISPATCHED
        ) {
            try {
                val currentNetworkState =
                    networkMonitor.getCurrentState()

                val validationResult =
                    MeasurementNetworkValidator.validate(
                        currentNetworkState
                    )

                val errorMessage =
                    getNetworkErrorMessage(validationResult)

                if (errorMessage != null) {
                    _speedTestState.value = SpeedTestState.Error(
                        message = errorMessage
                    )

                    return@launch
                }

                val initialState =
                    networkGuard.captureInitialState()

                val initialValidationResult =
                    MeasurementNetworkValidator.validate(
                        initialState
                    )

                val initialErrorMessage =
                    getNetworkErrorMessage(initialValidationResult)

                if (initialErrorMessage != null) {
                    _speedTestState.value = SpeedTestState.Error(
                        message = initialErrorMessage
                    )

                    return@launch
                }

                ensureActive()

                _speedTestState.value = SpeedTestState.Running

                val result = networkGuard.executeWhileStable(
                    initialState = initialState
                ) {
                    metadataSource.withSession(initialState) { session ->
                        currentCoroutineContext().ensureActive()
                        val startedAt = now()
                        val speedTest = speedTestService.measure()
                        currentCoroutineContext().ensureActive()
                        LiveSignalMeasurementResult(
                            speedTest = speedTest,
                            transport = initialState.transport,
                            metadata = session.verify(),
                            auditoriumId = auditoriumId,
                            startedAt = startedAt
                        )
                    }
                }

                ensureActive()

                _speedTestState.value = SpeedTestState.Success(
                    result
                )

            } catch (e: CancellationException) {
                _speedTestState.value = SpeedTestState.Idle

                throw e

            } catch (e: NetworkChangedException) {
                if (!isActive) {
                    _speedTestState.value = SpeedTestState.Idle

                    ensureActive()
                }

                _speedTestState.value = SpeedTestState.Error(
                    message = "Сетевое подключение изменилось. " +
                            "Попробуйте выполнить измерение ещё раз"
                )

            } catch (e: Exception) {
                if (!isActive) {
                    _speedTestState.value = SpeedTestState.Idle

                    ensureActive()
                }

                Logger.getLogger("NDT7").warning(
                    "Measurement failed: " +
                            "${e.javaClass.simpleName}: " +
                            e.message.orEmpty().replace(
                                Regex("(?i)(wss?|https?)://\\S+"),
                                "[REDACTED_URL]"
                            )
                )

                _speedTestState.value = SpeedTestState.Error(
                    message = if (e is MeasurementRateLimitedException) {
                        val retryAfter = e.retryAfter
                        if (retryAfter != null) {
                            val seconds = retryAfter.seconds + if (retryAfter.nano > 0) 1 else 0
                            "Слишком много запросов. Повторите измерение через $seconds сек."
                        } else {
                            "Слишком много запросов. Попробуйте выполнить измерение позже."
                        }
                    } else {
                        "Не удалось выполнить измерение"
                    }
                )
            }
        }
    }

    fun cancelMeasurement() {
        measurementJob?.cancel()
    }

    /**
     * Преобразует результат проверки сетевого подключения
     * в сообщение об ошибке для пользователя.
     *
     * Возвращает null, если выполнение измерения разрешено.
     */
    private fun getNetworkErrorMessage(
        result: MeasurementNetworkValidationResult
    ): String? {
        return when (result) {
            MeasurementNetworkValidationResult.ALLOWED ->
                null

            MeasurementNetworkValidationResult.VPN_ACTIVE ->
                "Отключите VPN перед измерением скорости"

            MeasurementNetworkValidationResult.NO_CONNECTION ->
                "Отсутствует сетевое подключение"

            MeasurementNetworkValidationResult.UNKNOWN_NETWORK ->
                "Не удалось определить состояние сети. Попробуйте ещё раз"

            MeasurementNetworkValidationResult.UNSUPPORTED_TRANSPORT ->
                "Подключитесь к Wi-Fi или мобильной сети"

            MeasurementNetworkValidationResult.NO_INTERNET ->
                "Нет подтверждённого доступа к интернету"
        }
    }

    companion object {

        fun factory(
            repository: MeasurementRepository,
            speedTestService: SpeedTestService,
            networkMonitor: NetworkMonitor,
            metadataSource: MeasurementMetadataSource
        ): ViewModelProvider.Factory {

            return object : ViewModelProvider.Factory {

                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(
                    modelClass: Class<T>
                ): T {
                    require(
                        modelClass.isAssignableFrom(
                            MeasurementViewModel::class.java
                        )
                    )

                    return MeasurementViewModel(
                        repository = repository,
                        speedTestService = speedTestService,
                        networkMonitor = networkMonitor,
                        metadataSource = metadataSource
                    ) as T
                }
            }
        }
    }
}
