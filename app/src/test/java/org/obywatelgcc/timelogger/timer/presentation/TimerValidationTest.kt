package org.obywatelgcc.timelogger.timer.presentation

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDateTime

class TimerValidationTest : ShouldSpec({
    val start = LocalDateTime.of(2026, 1, 1, 10, 0, 0)

    context("validateForSave") {
        should("reject an empty title") {
            validateForSave("", start, start.plusSeconds(5)) shouldBe ValidationResult.EMPTY_TITLE
        }

        should("reject a title made of spaces") {
            validateForSave("   ", start, start.plusSeconds(5)) shouldBe ValidationResult.EMPTY_TITLE
        }

        should("reject an empty title before a reversed range") {
            validateForSave("  ", start, start.minusMinutes(1)) shouldBe ValidationResult.EMPTY_TITLE
        }

        should("reject end before start") {
            validateForSave("Work", start, start.minusSeconds(1)) shouldBe ValidationResult.END_BEFORE_START
        }

        should("reject a zero duration") {
            validateForSave("Work", start, start) shouldBe ValidationResult.DURATION_TOO_SHORT
        }

        should("accept a one second duration") {
            validateForSave(" Work ", start, start.plusSeconds(1)) shouldBe ValidationResult.OK
        }
    }
})
