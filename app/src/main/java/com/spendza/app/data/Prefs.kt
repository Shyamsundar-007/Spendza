package com.spendza.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

data class Prefs(
    val currency: String = "INR",
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val appLock: Boolean = false,
    val onboarded: Boolean = false,
    /** Budget usage percent at which Intelligence warns that a category is close to its limit. */
    val warnPct: Int = 80,
    /** Detected recurring payments the user dismissed or already turned into subscriptions. */
    val dismissedRecurring: Set<String> = emptySet(),
)

private val Context.spendzaStore by preferencesDataStore(name = "spendza_prefs")

class PrefsRepository(private val ctx: Context) {
    private object K {
        val currency = stringPreferencesKey("currency")
        val theme = stringPreferencesKey("theme")
        val lock = booleanPreferencesKey("app_lock")
        val onboarded = booleanPreferencesKey("onboarded")
        val warnPct = intPreferencesKey("warn_pct")
        val dismissed = stringSetPreferencesKey("dismissed_recurring")
    }

    val flow: Flow<Prefs> = ctx.spendzaStore.data.map { p ->
        Prefs(
            currency = p[K.currency] ?: "INR",
            theme = runCatching { ThemeMode.valueOf(p[K.theme] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
            appLock = p[K.lock] ?: false,
            onboarded = p[K.onboarded] ?: false,
            warnPct = (p[K.warnPct] ?: 80).coerceIn(50, 95),
            dismissedRecurring = p[K.dismissed] ?: emptySet(),
        )
    }

    suspend fun setCurrency(code: String) { ctx.spendzaStore.edit { it[K.currency] = code } }
    suspend fun setTheme(mode: ThemeMode) { ctx.spendzaStore.edit { it[K.theme] = mode.name } }
    suspend fun setAppLock(on: Boolean) { ctx.spendzaStore.edit { it[K.lock] = on } }
    suspend fun setWarnPct(pct: Int) { ctx.spendzaStore.edit { it[K.warnPct] = pct.coerceIn(50, 95) } }
    suspend fun dismissRecurring(key: String) { ctx.spendzaStore.edit { it[K.dismissed] = (it[K.dismissed] ?: emptySet()) + key } }
    suspend fun setOnboarded() { ctx.spendzaStore.edit { it[K.onboarded] = true } }
}
