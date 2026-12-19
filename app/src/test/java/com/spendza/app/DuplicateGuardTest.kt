package com.spendza.app

import com.spendza.app.data.DuplicateGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateGuardTest {
    @Test fun secondIdenticalSubmitInsideWindowIsDuplicate() {
        var now = 1_000L
        val g = DuplicateGuard(3_000L) { now }
        assertFalse(g.isDuplicate("a"))
        now += 500
        assertTrue(g.isDuplicate("a"))
    }

    @Test fun differentEntryIsNotDuplicate() {
        var now = 1_000L
        val g = DuplicateGuard(3_000L) { now }
        assertFalse(g.isDuplicate("a"))
        now += 100
        assertFalse(g.isDuplicate("b"))
        now += 100
        assertFalse(g.isDuplicate("a"))
    }

    @Test fun sameEntryAfterWindowIsAllowed() {
        var now = 1_000L
        val g = DuplicateGuard(3_000L) { now }
        assertFalse(g.isDuplicate("a"))
        now += 3_000
        assertFalse(g.isDuplicate("a"))
    }
}
