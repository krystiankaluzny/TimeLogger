package org.obywatelgcc.timelogger.timer.presentation.timer

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.obywatelgcc.timelogger.core.data.DataStoreManager
import org.obywatelgcc.timelogger.core.data.LocalDateTimeSerializer
import org.obywatelgcc.timelogger.core.presentation.BaseStateManager
import org.obywatelgcc.timelogger.timer.notification.RunningTimerNotifier
import org.obywatelgcc.timelogger.timer.notification.TimerStopBridge
import org.obywatelgcc.timelogger.timer.presentation.timer.TimerState.RunningState
import org.obywatelgcc.timelogger.utils.logDebug
import org.obywatelgcc.timelogger.utils.logInfo
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

class TimerStateManager(
    coroutineScope: CoroutineScope,
    savedStateHandle: SavedStateHandle,
    dataStoreManager: DataStoreManager,
    initialState: TimerState,
    private val runningTimerNotifier: RunningTimerNotifier,
    private val timerStopBridge: TimerStopBridge,
    private val eventTitle: () -> String,
) : BaseStateManager<TimerState>(coroutineScope, savedStateHandle, dataStoreManager, initialState) {

    private val tickerDelayMs = 1000L
    private var tickerJob: Job? = null

    private val timerEventPreferences =
        jsonDataStoreStateFlow(TimerEventPreferences.KEY, TimerEventPreferences())

    suspend fun init() {
        timerStopBridge.register(this)
        coroutineScope.coroutineContext.job.invokeOnCompletion {
            timerStopBridge.unregister(this@TimerStateManager)
        }
        logInfo("init")
        val now = currentLocalDateTime()
        state.update { it.copy(startDateTime = now, endDateTime = now) }

        timerEventPreferences.loadFormDataStore()
        if (timerEventPreferences.value.endDateTime < timerEventPreferences.value.startDateTime) {
            timerEventPreferences.edit { preferences ->
                preferences.copy(
                    endDateTime = timerEventPreferences.value.startDateTime
                )
            }
        }

        val loaded = timerEventPreferences.value
        val endDateTime = if (loaded.timerRunningState == RunningState.STARTED) {
            currentLocalDateTime()
        } else {
            loaded.endDateTime
        }
        state.update {
            it.copy(
                startDateTime = loaded.startDateTime,
                endDateTime = endDateTime,
                runningState = loaded.timerRunningState
            )
        }

        if (loaded.timerRunningState == RunningState.STARTED) {
            startTimer()
        }
    }

    fun start() {
        if (state.value.runningState == RunningState.READY_TO_START) {
            startTimer()
        }
    }

    fun stop() {
        if (state.value.runningState == RunningState.STARTED) {
            cancelTicker()
            runningTimerNotifier.cancel()
            val now = currentLocalDateTime()
            state.update {
                it.copy(
                    runningState = RunningState.STOPPED,
                    endDateTime = now
                )
            }

            timerEventPreferences.edit { preferences ->
                preferences.copy(
                    timerRunningState = RunningState.STOPPED,
                    endDateTime = now
                )
            }
        }
    }

    fun resume() {
        if (state.value.runningState == RunningState.STOPPED) {
            startTimer()
        }
    }

    fun reset(startDateTime: LocalDateTime? = null) {
        cancelTicker()
        runningTimerNotifier.cancel()
        val now = currentLocalDateTime()
        state.update {
            it.copy(
                runningState = RunningState.READY_TO_START,
                startDateTime = startDateTime ?: now,
                endDateTime = now
            )
        }

        timerEventPreferences.edit { preferences ->
            preferences.copy(
                timerRunningState = state.value.runningState,
                startDateTime = state.value.startDateTime,
                endDateTime = state.value.endDateTime
            )
        }
    }

    private fun startTimer() {
        cancelTicker()
        state.update {
            it.copy(
                runningState = RunningState.STARTED,
                endDateTime = currentLocalDateTime()
            )
        }
        val job = coroutineScope.launch {
            while (isActive && state.value.runningState == RunningState.STARTED) {
                logDebug("tick $this@TimerStateManager - $this")
                refreshEndDateTime()
                delay(tickerDelayMs)
            }
        }
        tickerJob = job
        job.invokeOnCompletion {
            if (tickerJob === job) tickerJob = null
        }

        timerEventPreferences.edit { preferences ->
            preferences.copy(
                timerRunningState = RunningState.STARTED,
                startDateTime = state.value.startDateTime
            )
        }
        showRunningNotificationIfStarted()
    }

    fun showRunningNotificationIfStarted() {
        if (state.value.runningState == RunningState.STARTED) {
            runningTimerNotifier.show(state.value.startDateTime, eventTitle())
        }
    }

    private fun cancelTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    fun updateStartDate(localDate: LocalDate) {
        state.update { it.copy(startDateTime = LocalDateTime.of(localDate, it.startDateTime.toLocalTime())) }
        timerEventPreferences.edit { preferences -> preferences.copy(startDateTime = state.value.startDateTime) }
    }

    fun updateStartTime(localTime: LocalTime) {
        state.update { it.copy(startDateTime = LocalDateTime.of(it.startDateTime.toLocalDate(), localTime)) }
        timerEventPreferences.edit { preferences -> preferences.copy(startDateTime = state.value.startDateTime) }
    }

    fun updateEndDate(localDate: LocalDate) {
        state.update { it.copy(endDateTime = LocalDateTime.of(localDate, it.endDateTime.toLocalTime())) }
        timerEventPreferences.edit { preferences -> preferences.copy(endDateTime = state.value.endDateTime) }
    }

    fun updateEndTime(localTime: LocalTime) {
        state.update { it.copy(endDateTime = LocalDateTime.of(it.endDateTime.toLocalDate(), localTime)) }
        timerEventPreferences.edit { preferences -> preferences.copy(endDateTime = state.value.endDateTime) }
    }

    private fun refreshEndDateTime() {
        if (state.value.runningState != RunningState.STARTED) return
        state.update { it.copy(endDateTime = currentLocalDateTime()) }
    }

    private fun currentLocalDateTime(): LocalDateTime {
        return LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
    }

    fun offsetStartTime(value: Long, unit: ChronoUnit) {
        state.update { it.copy(startDateTime = it.startDateTime.plus(value, unit)) }
        timerEventPreferences.edit { preferences -> preferences.copy(startDateTime = state.value.startDateTime) }
    }

    fun offsetEndTime(value: Long, unit: ChronoUnit) {
        state.update { it.copy(endDateTime = it.endDateTime.plus(value, unit)) }
        timerEventPreferences.edit { preferences -> preferences.copy(endDateTime = state.value.endDateTime) }
    }
}


@Serializable
data class TimerEventPreferences(
    @Serializable(LocalDateTimeSerializer::class)
    var startDateTime: LocalDateTime = MIN,
    @Serializable(LocalDateTimeSerializer::class)
    var endDateTime: LocalDateTime = MIN,
    var timerRunningState: RunningState = RunningState.READY_TO_START
) {
    companion object {
        const val KEY = "timerEventPreferences_v4"
        private val MIN = LocalDateTime.of(2000, 1, 1, 12, 0)
    }
}
