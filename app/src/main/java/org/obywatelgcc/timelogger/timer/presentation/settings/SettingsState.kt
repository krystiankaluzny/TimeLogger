package org.obywatelgcc.timelogger.timer.presentation.settings

import kotlinx.serialization.Serializable

data class SettingsState(
    val savingType: SavingType = SavingType.SaveOnly
) {

    @Serializable
    sealed class SavingType(val description: String) {

        @Serializable
        object SaveOnly : SavingType("Save only")

        @Serializable
        object SaveAndStartFromNow : SavingType("Save and start from now")

        @Serializable
        object SaveAndStartFromLastEvent : SavingType("Save and continue from end")

        fun next(): SavingType = when (this) {
            SaveOnly -> SaveAndStartFromNow
            SaveAndStartFromNow -> SaveAndStartFromLastEvent
            SaveAndStartFromLastEvent -> SaveOnly
        }
    }
}