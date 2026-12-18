package org.obywatelgcc.timelogger.timer.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.obywatelgcc.timelogger.core.data.DataStoreManager
import org.obywatelgcc.timelogger.core.model.Calendar
import org.obywatelgcc.timelogger.core.model.CalendarEvent
import org.obywatelgcc.timelogger.core.model.CalendarRepository
import org.obywatelgcc.timelogger.settings.model.SettingsProvider
import org.obywatelgcc.timelogger.timer.notification.RunningTimerNotifier
import org.obywatelgcc.timelogger.timer.notification.TimerStopBridge
import org.obywatelgcc.timelogger.timer.presentation.settings.SettingsState
import org.obywatelgcc.timelogger.timer.presentation.settings.SettingsState.SavingType
import org.obywatelgcc.timelogger.timer.presentation.settings.SettingsStateManager
import org.obywatelgcc.timelogger.timer.presentation.timer.TimerState
import org.obywatelgcc.timelogger.timer.presentation.timer.TimerStateManager
import org.obywatelgcc.timelogger.timer.presentation.title.TitleState
import org.obywatelgcc.timelogger.timer.presentation.title.TitleStateManager
import org.obywatelgcc.timelogger.utils.logDebug

class TimerViewModel(
    savedStateHandle: SavedStateHandle,
    dataSoreManager: DataStoreManager,
    private val calendarRepository: CalendarRepository,
    private val settingsProvider: SettingsProvider,
    runningTimerNotifier: RunningTimerNotifier,
    timerStopBridge: TimerStopBridge,
) : ViewModel() {

    private val titleStateManager =
        TitleStateManager(viewModelScope, savedStateHandle, dataSoreManager, TitleState(), calendarRepository)
    private val timerStateManager =
        TimerStateManager(
            viewModelScope,
            savedStateHandle,
            dataSoreManager,
            TimerState(),
            runningTimerNotifier,
            timerStopBridge,
            eventTitle = { titleStateManager.state.value.eventTitle },
        )
    private val settingsStateManager =
        SettingsStateManager(viewModelScope, savedStateHandle, dataSoreManager, SettingsState())

    private val _initialized = MutableStateFlow(false)
    private var initStarted = false

    init {
        viewModelScope.launch { initData() }
    }

    val initialized = _initialized
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val timerState = timerStateManager.state.asStateFlow()
    val titleState = titleStateManager.state.asStateFlow()
    val settingsState = settingsStateManager.state.asStateFlow()

    private val _effectsChannel = Channel<TimerEffect>()
    val effectsFlow = _effectsChannel.receiveAsFlow()

    override fun onCleared() {
        logDebug("onCleared")
    }

    fun onAction(action: TimerAction) =
        when (action) {
            is TimerAction.SelectColor -> titleStateManager.selectColor(action.color)
            is TimerAction.UpdateTitle -> {
                titleStateManager.updateTitle(action.title)
                timerStateManager.showRunningNotificationIfStarted()
            }

            is TimerAction.SelectSuggestion -> {
                titleStateManager.selectSuggestion(action.suggestion)
                titleStateManager.selectSuggestedColor(action.suggestion.color)
                timerStateManager.showRunningNotificationIfStarted()
            }

            TimerAction.StartTimer -> {
                timerStateManager.start()
                requestNotificationPermission()
            }
            TimerAction.StopTimer -> timerStateManager.stop()
            TimerAction.ResumeTimer -> {
                timerStateManager.resume()
                requestNotificationPermission()
            }
            TimerAction.RestartTimer -> timerStateManager.reset()
            is TimerAction.UpdateStartDate -> timerStateManager.updateStartDate(action.date)
            is TimerAction.UpdateStartTime -> timerStateManager.updateStartTime(action.time)
            is TimerAction.UpdateEndDate -> timerStateManager.updateEndDate(action.date)
            is TimerAction.UpdateEndTime -> timerStateManager.updateEndTime(action.time)
            is TimerAction.OffsetStartTime -> timerStateManager.offsetStartTime(action.value, action.unit)
            is TimerAction.OffsetEndTime -> timerStateManager.offsetEndTime(action.value, action.unit)
            is TimerAction.UpdateSavingType -> settingsStateManager.updateSavingType(action.newSavingType)
            TimerAction.TrySave -> trySave()
        }

    fun onNotificationPermissionGranted() {
        timerStateManager.showRunningNotificationIfStarted()
    }

    private fun requestNotificationPermission() {
        viewModelScope.launch {
            _effectsChannel.send(TimerEffect.RequestNotificationPermission)
        }
    }

    private suspend fun initData() {
        if (initStarted) return
        initStarted = true
        logDebug("initData")
        titleStateManager.init(settingsProvider.calendarSettings.value)

        viewModelScope.launch {
            settingsProvider.calendarSettings.collect { calendarSettings ->
                titleStateManager.updateCalendar(calendarSettings)
                if (calendarSettings.selectedCalendar == Calendar.Empty) {
                    _effectsChannel.send(TimerEffect.NoCalendarSelected)
                }
            }
        }

        timerStateManager.init()
        settingsStateManager.init()

        _initialized.update { true }
    }

    private fun trySave() {
        val selectedCalendar = settingsProvider.calendarSettings.value.selectedCalendar

        viewModelScope.launch {
            val validationResult = if (selectedCalendar == Calendar.Empty) {
                ValidationResult.INVALID_CALENDAR
            } else {
                validateForSave(
                    titleState.value.eventTitle,
                    timerState.value.startDateTime,
                    timerState.value.endDateTime
                )
            }

            if (validationResult == ValidationResult.OK) {
                timerStateManager.stop()
                val localTitleState = titleState.value
                val localTimerState = timerState.value

                val event = CalendarEvent.of(
                    localTitleState.eventTitleTrim,
                    localTimerState.startDateTime,
                    localTimerState.endDateTime,
                    localTitleState.selectedColor
                )

                val result = calendarRepository.addEventToCalendar(selectedCalendar, event)
                handleSaveResult(result)
            }

            handleValidationResult(validationResult)
        }
    }

    private suspend fun handleSaveResult(result: CalendarRepository.AddEventResult) {
        when (result.status) {
            CalendarRepository.AddEventResult.Status.ALREADY_EXISTS -> _effectsChannel.send(TimerEffect.SavingMessage("Already exists"))
            CalendarRepository.AddEventResult.Status.CREATED -> {
                when (settingsState.value.savingType) {
                    SavingType.SaveOnly -> {
                        timerStateManager.reset()
                    }

                    SavingType.SaveAndStartFromNow -> {
                        timerStateManager.reset()
                        titleStateManager.clearTitle()
                        timerStateManager.start()
                        titleStateManager.shiftColor()
                    }

                    SavingType.SaveAndStartFromLastEvent -> {
                        timerStateManager.reset(startDateTime = result.entry.timeRange.to.toLocalDateTime())
                        titleStateManager.clearTitle()
                        timerStateManager.start()
                        titleStateManager.shiftColor()
                    }
                }

                _effectsChannel.send(TimerEffect.SavingMessage("Successfully saved"))
            }

            CalendarRepository.AddEventResult.Status.ERROR -> _effectsChannel.send(TimerEffect.SavingMessage("Saving failed"))
        }
    }

    private suspend fun handleValidationResult(validationResult: ValidationResult) {
        when (validationResult) {
            ValidationResult.OK -> {}
            ValidationResult.EMPTY_TITLE -> _effectsChannel.send(TimerEffect.ValidationError("Empty title"))
            ValidationResult.DURATION_TOO_SHORT -> _effectsChannel.send(TimerEffect.ValidationError("Duration too short"))
            ValidationResult.END_BEFORE_START -> _effectsChannel.send(TimerEffect.ValidationError("End before start"))
            ValidationResult.INVALID_CALENDAR -> _effectsChannel.send(TimerEffect.NoCalendarSelected)
        }
    }
}
