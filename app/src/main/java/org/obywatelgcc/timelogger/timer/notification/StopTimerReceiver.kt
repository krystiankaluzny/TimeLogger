package org.obywatelgcc.timelogger.timer.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class StopTimerReceiver : BroadcastReceiver(), KoinComponent {

    private val timerStopBridge: TimerStopBridge by inject()

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_STOP) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                timerStopBridge.stopFromNotification()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_STOP = "org.obywatelgcc.timelogger.timer.STOP"
    }
}
