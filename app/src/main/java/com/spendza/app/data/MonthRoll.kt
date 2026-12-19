package com.spendza.app.data

import java.time.YearMonth

object MonthRoll {
    /** The month to show after the calendar moved on: follow it only if the user was viewing the month that just ended. */
    fun next(current: YearMonth, known: YearMonth, now: YearMonth): YearMonth =
        if (now != known && current == known) now else current
}
