package org.obywatelgcc.timelogger.timer.notification

import kotlinx.coroutines.flow.first
import org.obywatelgcc.timelogger.core.data.DataStoreManager
import org.obywatelgcc.timelogger.timer.presentation.timer.TimerEventPreferences
import org.obywatelgcc.timelogger.timer.presentation.timer.TimerState.RunningState
import org.obywatelgcc.timelogger.timer.presentation.timer.TimerStateManager
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

class TimerStopBridge(
    private val dataStoreManager: DataStoreManager,
    private val runningTimerNotifier: RunningTimerNotifier
) {
    @Volatile
    private var handler: TimerStateManager? = null

    fun register(manager: TimerStateManager) {
        handler = manager
    }

    fun unregister(manager: TimerStateManager) {
        if (handler === manager) handler = null
    }

    suspend fun stopFromNotification() {
        val manager = handler
        if (manager != null) {
            manager.stop()
            return
        }

        persistStoppedIfRunning()
        runningTimerNotifier.cancel()
    }

    private suspend fun persistStoppedIfRunning() {
        val serializer = TimerEventPreferences.serializer()
        val current = dataStoreManager
            .getFromJson(TimerEventPreferences.KEY, serializer)
            .first()
            ?: return
        if (current.timerRunningState != RunningState.STARTED) return

        dataStoreManager.saveAsJson(
            TimerEventPreferences.KEY,
            current.copy(
                endDateTime = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS),
                timerRunningState = RunningState.STOPPED
            ),
            serializer
        )
    }
}
