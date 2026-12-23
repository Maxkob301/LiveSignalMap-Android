package com.livesignalmap.mobile.ui.measurement

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.AppModeStore
import com.livesignalmap.mobile.data.MLabConsentStore
import com.livesignalmap.mobile.data.MLabMeasurementQuota
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.data.repository.toMeasurementEntity
import com.livesignalmap.mobile.domain.service.NetworkMonitor
import com.livesignalmap.mobile.domain.service.CampusLocationChecker
import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.service.SpeedTestService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.logging.Logger
import com.livesignalmap.mobile.domain.model.MeasurementNetworkValidationResult
import com.livesignalmap.mobile.domain.model.LiveSignalMeasurementResult
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.validation.MeasurementNetworkValidator
import com.livesignalmap.mobile.domain.exception.MeasurementRateLimitedException
import com.livesignalmap.mobile.domain.exception.NetworkChangedException
import com.livesignalmap.mobile.domain.service.MeasurementNetworkGuard
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

class MeasurementViewModel(
    private val repository: MeasurementRepository,
    private val speedTestService: SpeedTestService,
    private val networkMonitor: NetworkMonitor,
    private val metadataSource: MeasurementMetadataSource,
    private val campusLocationChecker: CampusLocationChecker,
    private val now: () -> Instant = Instant::now,
    private val elapsedMillis: () -> Long = SystemClock::elapsedRealtime,
    private val enqueueMeasurementRetry: suspend (MeasurementEntity) -> Unit = {},
    private val appMode: AppModeStore = AppModeStore(),
    private val mLabConsent: MLabConsentStore = MLabConsentStore(),
    private val mLabQuota: MLabMeasurementQuota = MLabMeasurementQuota()
) : ViewModel() {

    private val networkGuard = MeasurementNetworkGuard(
        networkMonitor = networkMonitor
    )
    @Volatile private var measurementJob: Job? = null
    @Volatile private var mLabConfirmation: PendingMLabConsent? = null
    private var localConfirmation: CompletableDeferred<Unit>? = null

    private val _speedTestState =
        MutableStateFlow<SpeedTestState>(SpeedTestState.Idle)

    val speedTestState: StateFlow<SpeedTestState> =
        _speedTestState.asStateFlow()

    val mLabConsentRemembered = mLabConsent.isRemembered

    private val _historyUnavailable = MutableStateFlow(false)
    val historyUnavailable: StateFlow<Boolean> = _historyUnavailable.asStateFlow()

    private val _retryScheduleFailed = MutableStateFlow(false)
    val retryScheduleFailed: StateFlow<Boolean> = _retryScheduleFailed.asStateFlow()

    fun retryMeasurementSync(measurement: MeasurementEntity) {
        viewModelScope.launch {
            _retryScheduleFailed.value = false
            try {
                enqueueMeasurementRetry(measurement)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _retryScheduleFailed.value = true
            }
        }
    }

    internal val measurementHistory = repository.measurements

    val measurements: StateFlow<List<MeasurementEntity>> =
        measurementHistory
            .onEach { _historyUnavailable.value = false }
            .catch { _historyUnavailable.value = true }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    fun canRequestLocationPermission(): Boolean =
        MeasurementNetworkValidator.validate(networkMonitor.getCurrentState()) ==
            MeasurementNetworkValidationResult.ALLOWED

    @Synchronized
    fun startMeasurement(auditoriumId: Long? = null) {
        if (measurementJob?.isCompleted == false) return
        val allowServerSubmission = appMode.selection.value.mode == AppMode.MAIN

        viewModelScope.launch(
            start = CoroutineStart.UNDISPATCHED
        ) {
            measurementJob = currentCoroutineContext().job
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

                awaitMLabConsent()
                ensureActive()
                _speedTestState.value = SpeedTestState.CheckingLocation
                val location = campusLocationChecker.check()
                if (location.status != CampusLocationStatus.INSIDE) {
                    confirmLocalIfNeeded(location.at(elapsedMillis()))
                }
                ensureActive()

                val initialState =
                    networkGuard.awaitInitialState()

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
                        var currentLocation = location.at(elapsedMillis())
                        if (location.status == CampusLocationStatus.INSIDE) {
                            if (currentLocation.reason == LocalOnlyReason.LOCATION_STALE) {
                                _speedTestState.value = SpeedTestState.CheckingLocation
                                currentLocation = campusLocationChecker.check().at(elapsedMillis())
                            }
                            confirmLocalIfNeeded(currentLocation)
                            _speedTestState.value = SpeedTestState.Running
                        }
                        currentCoroutineContext().ensureActive()
                        val startedAt = now()
                        val speedTest = mLabQuota.measure(
                            beforeReserve = { networkGuard.requireCurrentNetwork(initialState) },
                            start = speedTestService::measure
                        )
                        currentCoroutineContext().ensureActive()
                        LiveSignalMeasurementResult(
                            speedTest = speedTest,
                            transport = initialState.transport,
                            metadata = session.verify(),
                            auditoriumId = auditoriumId,
                            startedAt = startedAt,
                            campusLocationStatus = currentLocation.status,
                            campusLocationReason = currentLocation.reason
                        )
                    }
                }

                ensureActive()

                // После начала записи дожидаемся её результата даже при отмене замера.
                withContext(NonCancellable) {
                    _speedTestState.value = SpeedTestState.Saving
                    val entity = result.toMeasurementEntity(UUID.randomUUID().toString(), allowServerSubmission)
                    val savedStatus = saveResult(entity)
                    _speedTestState.value = SpeedTestState.Success(result, savedStatus, entity.localOnlyReason)
                }

            } catch (e: CancellationException) {
                if (_speedTestState.value !is SpeedTestState.Success) {
                    _speedTestState.value = SpeedTestState.Idle
                }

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

            } catch (e: MLabMeasurementQuota.Exhausted) {
                _speedTestState.value = SpeedTestState.QuotaReached(e.retryAfter)

            } catch (e: Exception) {
                if (!isActive) {
                    _speedTestState.value = SpeedTestState.Idle

                    ensureActive()
                }

                Logger.getLogger("NDT7").warning(
                    "Measurement failed: ${e.javaClass.simpleName}"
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

    @Synchronized
    fun resetMeasurement() {
        if (measurementJob?.isCompleted == false) return
        when (_speedTestState.value) {
            is SpeedTestState.Success, is SpeedTestState.Error, is SpeedTestState.QuotaReached ->
                _speedTestState.value = SpeedTestState.Idle
            else -> Unit
        }
    }

    fun respondToMLabConsent(prompt: SpeedTestState.ConfirmMLabConsent, remember: Boolean?) {
        val pending = mLabConfirmation ?: return
        if (pending.prompt === prompt) pending.response.complete(remember)
    }

    fun revokeMLabConsent() = mLabConsent.revoke()

    private suspend fun awaitMLabConsent() {
        if (mLabConsent.isRemembered.value) return
        val pending = PendingMLabConsent()
        mLabConfirmation = pending
        _speedTestState.value = pending.prompt
        try {
            val remember = pending.response.await() ?: throw CancellationException()
            currentCoroutineContext().ensureActive()
            if (remember) mLabConsent.remember()
        } finally {
            mLabConfirmation = null
        }
    }

    private class PendingMLabConsent {
        val prompt = SpeedTestState.ConfirmMLabConsent()
        val response = CompletableDeferred<Boolean?>()
    }

    fun confirmLocalMeasurement() {
        localConfirmation?.complete(Unit)
    }

    private suspend fun confirmLocalIfNeeded(check: CampusLocationCheck) {
        if (check.status == CampusLocationStatus.INSIDE) return
        val confirmation = CompletableDeferred<Unit>()
        localConfirmation = confirmation
        _speedTestState.value = SpeedTestState.ConfirmLocal(check)
        try {
            confirmation.await()
        } finally {
            localConfirmation = null
        }
    }

    private suspend fun saveResult(entity: MeasurementEntity): MeasurementSyncStatus? {
        return try {
            repository.saveMeasurement(entity)
            entity.syncStatus
        } catch (_: Exception) {
            // Если ответ о записи потерян, сверяем уже созданный UUID без повторной вставки.
            runCatching { repository.getMeasurementById(entity.id) }
                .getOrNull()
                ?.takeIf { it == entity }
                ?.syncStatus
        }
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
            metadataSource: MeasurementMetadataSource,
            campusLocationChecker: CampusLocationChecker,
            enqueueMeasurementRetry: suspend (MeasurementEntity) -> Unit = {},
            appMode: AppModeStore = AppModeStore(),
            mLabConsent: MLabConsentStore = MLabConsentStore(),
            mLabQuota: MLabMeasurementQuota = MLabMeasurementQuota()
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
                        metadataSource = metadataSource,
                        campusLocationChecker = campusLocationChecker,
                        enqueueMeasurementRetry = enqueueMeasurementRetry,
                        appMode = appMode,
                        mLabConsent = mLabConsent,
                        mLabQuota = mLabQuota
                    ) as T
                }
            }
        }
    }
}
