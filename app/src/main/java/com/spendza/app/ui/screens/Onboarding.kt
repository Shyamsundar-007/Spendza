package com.spendza.app.ui.screens

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spendza.app.R
import com.spendza.app.ui.Gap
import com.spendza.app.ui.HGap
import com.spendza.app.ui.Sp
import com.spendza.app.ui.SpButton
import com.spendza.app.ui.enter
import com.spendza.app.ui.numStyle

@Composable
private fun Feature(icon: ImageVector, title: String, body: String, modifier: Modifier) {
    val c = Sp.c
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(c.brandSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.brand, modifier = Modifier.size(22.dp))
        }
        HGap(14)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.ink)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = c.inkMuted)
        }
    }
}

@Composable
fun OnboardingScreen(onStart: () -> Unit) {
    val c = Sp.c
    Column(
        Modifier.fillMaxSize().background(c.bg).pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Image(painterResource(R.drawable.spendza_logo), "Spendza logo", Modifier.size(230.dp).enter(0))
        Text("Spendza", style = numStyle(44), color = c.ink, modifier = Modifier.enter(1))
        Gap(6)
        Text("Money, kept quietly.", style = MaterialTheme.typography.bodyLarge, color = c.inkMuted, modifier = Modifier.enter(2))
        Gap(30)
        Feature(Icons.Outlined.Lock, "Private by design", "Everything stays on this device. No account, no tracking.", Modifier.enter(3))
        Gap(16)
        Feature(Icons.Outlined.Insights, "A clear picture", "Budgets, trends and category insights from your own data.", Modifier.enter(4))
        Gap(16)
        Feature(Icons.Outlined.Savings, "Built for every day", "Fast to add, easy to review, recurring payments handled.", Modifier.enter(5))
        Spacer(Modifier.weight(1f))
        SpButton("Start", onStart, Modifier.fillMaxWidth().enter(6))
        Gap(16)
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    val c = Sp.c
    // Prompt once, and only when in the foreground: this screen can be composed while another app (such as the
    // file picker) is still in front, where a biometric prompt is silently dropped.
    var asked by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (!asked) { asked = true; onUnlock() }
        onPauseOrDispose { }
    }
    Column(
        Modifier.fillMaxSize().background(c.bg).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().navigationBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Image(painterResource(R.drawable.spendza_logo), "Spendza logo", Modifier.size(200.dp))
        Text("Spendza is locked", style = numStyle(26), color = c.ink)
        Gap(6)
        Text("Verify it's you to continue.", style = MaterialTheme.typography.bodyMedium, color = c.inkMuted)
        Spacer(Modifier.weight(1f))
        SpButton("Unlock", onUnlock, Modifier.fillMaxWidth(), icon = Icons.Outlined.Lock)
        Gap(16)
    }
}

/** Shown only when the encrypted database cannot be opened. Nothing here deletes data. */
@Composable
fun RecoveryScreen(message: String, onRetry: () -> Unit, onStartEmpty: () -> Unit, hasData: Boolean = true) {
    val c = Sp.c
    var confirm by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().background(c.bg).padding(28.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (hasData) "Spendza can't open your data" else "Spendza can't set up secure storage", style = numStyle(22), color = c.ink)
        Spacer(Modifier.height(12.dp))
        Text("$message Restart the phone and try again." + (if (hasData) " If it still fails, start empty and restore your .spzb backup." else ""), color = c.inkMuted)
        Spacer(Modifier.height(24.dp))
        SpButton("Try again", onRetry, Modifier.fillMaxWidth())
        if (hasData) {
            Spacer(Modifier.height(12.dp))
            SpButton(
                if (confirm) "Tap again to start empty (old data is kept)" else "Start empty",
                { if (confirm) onStartEmpty() else confirm = true },
                Modifier.fillMaxWidth(),
            )
        }
    }
}

