package com.spendza.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.spendza.app.data.Assistant
import com.spendza.app.data.AssistantReply
import com.spendza.app.data.ChatMsg
import com.spendza.app.ui.FilterPill
import com.spendza.app.ui.Gap
import com.spendza.app.ui.HGap
import com.spendza.app.ui.Sp
import com.spendza.app.ui.pressable

private const val INTRO =
    "Hi! I answer questions about your debt, EMIs and monthly money using only the data on this phone. " +
        "I am not AI. I understand a fixed set of finance questions, and I show my assumptions. Try one of these."

@Composable
fun AssistantScreen(
    messages: List<ChatMsg>, ready: Boolean, onAsk: (String) -> Unit, onClear: () -> Unit, onBack: () -> Unit,
) {
    val c = Sp.c
    var text by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val lastReplyId = messages.lastOrNull { !it.fromUser }?.id
    val itemCount = 1 + (if (messages.isEmpty()) 1 else 0) + messages.size
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(itemCount - 1)
    }
    val canSend = ready && text.isNotBlank()
    fun send() {
        if (canSend) {
            onAsk(text.trim())
            text = ""
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = c.ink,
                modifier = Modifier.size(44.dp).pressable(haptic = true, onClick = onBack).padding(10.dp),
            )
            Text("Assistant", style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.weight(1f))
            if (messages.isNotEmpty()) {
                Icon(
                    Icons.Outlined.DeleteOutline, "Clear conversation", tint = c.inkMuted,
                    modifier = Modifier.size(44.dp).pressable(haptic = true, onClick = onClear).padding(10.dp),
                )
            }
        }
        LazyColumn(
            Modifier.weight(1f), state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "intro") { BotBubble { Text(INTRO, style = MaterialTheme.typography.bodyMedium, color = c.ink) } }
            if (messages.isEmpty()) {
                item(key = "suggestions") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Assistant.suggestions.forEach { s ->
                            val shape = RoundedCornerShape(14.dp)
                            Box(
                                Modifier.fillMaxWidth().clip(shape).pressable(haptic = true) { onAsk(s) }
                                    .background(c.surface).border(1.dp, c.border, shape).padding(14.dp),
                            ) { Text(s, style = MaterialTheme.typography.bodyMedium, color = c.ink) }
                        }
                    }
                }
            }
            items(messages, key = { it.id }) { m ->
                if (m.fromUser) UserBubble(m.text)
                else ReplyBubble(m.reply, m.id == lastReplyId, onAsk)
            }
        }
        Row(
            Modifier.fillMaxWidth().background(c.bg).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(300) }, modifier = Modifier.weight(1f),
                placeholder = { Text(if (ready) "Ask about your money" else "Loading your data...", color = c.inkMuted) },
                singleLine = true, shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.brand, unfocusedBorderColor = c.border, cursorColor = c.brand,
                    focusedTextColor = c.ink, unfocusedTextColor = c.ink,
                    focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
                ),
            )
            HGap(8)
            Box(
                Modifier.size(48.dp).pressable(enabled = canSend, haptic = true) { send() }
                    .clip(CircleShape).background(if (canSend) c.brand else c.surfaceAlt),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, "Send", tint = if (canSend) c.onBrand else c.inkMuted, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    val c = Sp.c
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)).background(c.brand).padding(12.dp),
        ) { Text(text, style = MaterialTheme.typography.bodyMedium, color = c.onBrand) }
    }
}

@Composable
private fun BotBubble(content: @Composable () -> Unit) {
    val c = Sp.c
    val shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.widthIn(max = 340.dp).clip(shape).background(c.surface).border(1.dp, c.border, shape).padding(14.dp)) {
            content()
        }
    }
}

@Composable
private fun ReplyBubble(reply: AssistantReply?, showFollowUps: Boolean, onAsk: (String) -> Unit) {
    if (reply == null) return
    val c = Sp.c
    Column {
        BotBubble {
            Column {
                Text(reply.title, style = MaterialTheme.typography.titleSmall, color = c.ink)
                reply.lines.forEach { line ->
                    Gap(6)
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = c.ink)
                }
                if (reply.assumptions.isNotEmpty()) {
                    Gap(12)
                    Text("Assumptions", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                    reply.assumptions.forEach { a ->
                        Gap(2)
                        Text("\u2022 $a", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                    }
                }
            }
        }
        if (showFollowUps && reply.followUps.isNotEmpty()) {
            Gap(8)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                reply.followUps.forEach { f -> FilterPill(f, false, { onAsk(f) }) }
            }
        }
    }
}
