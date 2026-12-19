package com.spendza.app

import androidx.biometric.BiometricManager

object LockPolicy {
    /**
     * True when the phone can no longer authenticate at all (no screen lock or biometrics enrolled, or no hardware).
     * Keeping the app locked then would trap the user's data, so the lock is switched off instead.
     * Temporary states such as a lockout after too many attempts are not covered: the user just waits.
     */
    fun lockIsUnrecoverable(status: Int): Boolean =
        status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED || status == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
}
