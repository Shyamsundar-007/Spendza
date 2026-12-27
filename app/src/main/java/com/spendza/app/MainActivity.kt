package com.spendza.app

import android.os.Build
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.lifecycleScope
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendza.app.data.AppDatabase
import com.spendza.app.data.DbVault
import com.spendza.app.data.ThemeMode
import com.spendza.app.ui.Sp
import com.spendza.app.ui.SpendzaApp
import com.spendza.app.ui.SpendzaTheme
import com.spendza.app.ui.screens.LockScreen
import com.spendza.app.ui.screens.RecoveryScreen

class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by viewModels()
    private var unlocked by mutableStateOf(false)
    private var databaseReady = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Converting an existing database happens once, off the main thread. The data is not touched until it is verified.
        if (!AppDatabase.isOpen && DbVault.needsEncryption(this)) {
            databaseReady = false
            setContent {
                SpendzaTheme(isSystemInDarkTheme()) {
                    Box(Modifier.fillMaxSize().background(Sp.c.bg), contentAlignment = Alignment.Center) {
                        Text("Securing your data…", color = Sp.c.inkMuted)
                    }
                }
            }
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { AppDatabase.get(applicationContext) }
                recreate()
            }
            return
        }
        // Opened before anything touches the view model: data that cannot be unlocked gets a screen, not a crash.
        try {
            AppDatabase.get(this)
        } catch (e: DbVault.Locked) {
            databaseReady = false
            setContent {
                SpendzaTheme(isSystemInDarkTheme()) {
                    RecoveryScreen(
                        message = e.message.orEmpty(),
                        hasData = e.hasData,
                        onRetry = ::recreate,
                        onStartEmpty = { DbVault.setAside(this); recreate() },
                    )
                }
            }
            return
        }
        setContent {
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            val p = prefs
            val dark = when (p?.theme) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                else -> isSystemInDarkTheme()
            }
            SpendzaTheme(dark) {
                Box(Modifier.fillMaxSize().background(Sp.c.bg)) {
                    val screens = rememberSaveableStateHolder()
                    if (p != null) {
                        LaunchedEffect(p.appLock) {
                            applySecureFlag(p.appLock)
                            if (!p.appLock) unlocked = true
                        }
                        // While locked the app is not composed at all: an overlay would leave sheets and dialogs
                        // (separate windows) on top of it, and would leave the content readable by accessibility.
                        if (p.appLock && !unlocked) {
                            LockScreen(onUnlock = ::tryUnlock)
                        } else {
                            screens.SaveableStateProvider("app") { SpendzaApp(vm, onSetLock = ::setLock) }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!databaseReady) return
        if (vm.prefs.value?.appLock == true) unlocked = false
    }

    override fun onStart() {
        super.onStart()
        if (databaseReady) vm.onForeground()
    }

    private fun tryUnlock() {
        val status = BiometricManager.from(this).canAuthenticate(authenticators())
        if (LockPolicy.lockIsUnrecoverable(status)) {
            // No screen lock or biometrics exist any more, so the prompt could never succeed and the data would be unreachable.
            vm.setAppLock(false)
            unlocked = true
            Toast.makeText(this, "App lock was turned off because this phone no longer has a screen lock or biometrics set up.", Toast.LENGTH_LONG).show()
            return
        }
        authenticate("Unlock Spendza") { unlocked = true }
    }

    /** Hides app content from the recents screen and screenshots while the lock is enabled. */
    private fun applySecureFlag(on: Boolean) {
        if (on) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun authenticators(): Int =
        if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_WEAK or DEVICE_CREDENTIAL else BIOMETRIC_WEAK

    private fun canAuthenticate(): Boolean =
        BiometricManager.from(this).canAuthenticate(authenticators()) == BiometricManager.BIOMETRIC_SUCCESS

    private fun authenticate(title: String, onSuccess: () -> Unit) {
        val prompt = BiometricPrompt(
            this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(authenticators())
            .apply { if (Build.VERSION.SDK_INT < 30) setNegativeButtonText("Cancel") }
            .build()
        prompt.authenticate(info)
    }

    private fun setLock(enable: Boolean) {
        if (!enable) { vm.setAppLock(false); return }
        if (!canAuthenticate()) {
            Toast.makeText(this, "Set up a fingerprint, face or screen lock in Android settings first.", Toast.LENGTH_LONG).show()
            return
        }
        authenticate("Confirm to turn on app lock") { vm.setAppLock(true); unlocked = true }
    }
}
