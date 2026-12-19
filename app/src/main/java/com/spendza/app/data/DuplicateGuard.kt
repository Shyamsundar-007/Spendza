package com.spendza.app.data

/**
 * Stops a double tap on Save from creating the same new transaction twice. An identical new entry
 * submitted again within [windowMs] is ignored. A genuine repeat a few seconds later is allowed.
 */
class DuplicateGuard(
    private val windowMs: Long = 3_000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private var lastSig: String? = null
    private var lastAt = 0L

    /** Releases [sig] after a failed save so the user's retry is not mistaken for a double tap. */
    fun forget(sig: String) {
        if (sig == lastSig) lastSig = null
    }

    fun isDuplicate(sig: String): Boolean {
        val now = clock()
        if (sig == lastSig && now - lastAt in 0 until windowMs) return true
        lastSig = sig
        lastAt = now
        return false
    }
}
