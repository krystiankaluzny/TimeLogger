package org.obywatelgcc.timelogger.timer.presentation

import java.time.Duration
import java.time.LocalDateTime

enum class ValidationResult {
    OK, EMPTY_TITLE, DURATION_TOO_SHORT, END_BEFORE_START, INVALID_CALENDAR
}

fun validateForSave(title: String, start: LocalDateTime, end: LocalDateTime): ValidationResult {
    if (title.trim().isEmpty()) {
        return ValidationResult.EMPTY_TITLE
    }
    if (end.isBefore(start)) {
        return ValidationResult.END_BEFORE_START
    }
    if (Duration.between(start, end) < Duration.ofSeconds(1)) {
        return ValidationResult.DURATION_TOO_SHORT
    }
    return ValidationResult.OK
}
