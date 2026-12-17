package com.spendza.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.CurrencyInfo
import com.spendza.app.data.Money
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

// ---------- formatting ----------

fun dayLabel(epochDay: Long, today: LocalDate = LocalDate.now()): String {
    val d = LocalDate.ofEpochDay(epochDay)
    return when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy"))
    }
}

fun fullDate(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"))
fun monthLabel(ym: YearMonth): String = ym.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
fun monthShort(ym: YearMonth): String = ym.format(DateTimeFormatter.ofPattern("MMM"))

// ---------- layout helpers ----------

@Composable fun Gap(h: Int) = Spacer(Modifier.height(h.dp))
@Composable fun HGap(w: Int) = Spacer(Modifier.width(w.dp))

// ---------- interaction ----------

/** Click with a springy press-in scale and optional haptic tick. */
fun Modifier.pressable(enabled: Boolean = true, haptic: Boolean = false, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) 0.965f else 1f,
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "press",
    )
    val hf = LocalHapticFeedback.current
    val current by rememberUpdatedState(onClick)
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled) {
            if (haptic) hf.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            current()
        }
}

/** Staggered fade + rise used for dashboard sections. */
fun Modifier.enter(index: Int): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 60L)
        a.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
    }
    this.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 48f }
}

/** Counts smoothly from the currently shown value to [target]. */
@Composable
fun animatedMinor(target: Long): Long {
    val shown = remember { mutableLongStateOf(0L) }
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) {
        val start = shown.longValue
        anim.snapTo(0f)
        anim.animateTo(1f, tween(750, easing = FastOutSlowInEasing)) {
            shown.longValue = start + ((target - start).toDouble() * value).toLong()
        }
        shown.longValue = target
    }
    return shown.longValue
}

@Composable
fun AnimatedAmount(
    minor: Long, cur: CurrencyInfo, style: TextStyle, color: Color,
    modifier: Modifier = Modifier, decimals: Boolean = true,
) {
    val v = animatedMinor(minor)
    Text(Money.format(v, cur, decimals), style = style, color = color, modifier = modifier, maxLines = 1)
}

// ---------- building blocks ----------

@Composable
fun SpCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = Sp.c
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(18.dp)),
    ) { content() }
}

@Composable
fun CategoryBadge(cat: CategoryEntity?, size: Dp = 44.dp) {
    val col = cat?.let { Color(it.color) } ?: Sp.c.inkMuted
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(col.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(CategoryIcons.get(cat?.iconKey ?: "more"), null, tint = col, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun SectionHeader(title: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    val c = Sp.c
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.weight(1f))
        if (actionLabel != null) {
            Text(
                actionLabel, style = MaterialTheme.typography.labelLarge, color = c.brand,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).pressable(onClick = onAction).padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
fun SpButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    filled: Boolean = true, enabled: Boolean = true, icon: ImageVector? = null, danger: Boolean = false,
) {
    val c = Sp.c
    val shape = RoundedCornerShape(14.dp)
    val bg = when { !filled -> Color.Transparent; danger -> c.expense; else -> c.brand }
    val fg = when { !filled -> if (danger) c.expense else c.ink; danger -> Color.White; else -> c.onBrand }
    Box(
        modifier
            .height(52.dp)
            .pressable(enabled = enabled, haptic = true, onClick = onClick)
            .clip(shape)
            .background(bg.copy(alpha = if (enabled) 1f else 0.4f))
            .then(if (!filled) Modifier.border(1.dp, c.border, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
            if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp)); HGap(8) }
            Text(text, style = MaterialTheme.typography.titleSmall, color = fg)
        }
    }
}

@Composable
fun SegmentedControl(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Sp.c
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(
        modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceAlt).padding(3.dp),
    ) {
        val segW = maxWidth / options.size
        val x by animateDpAsState(segW * selected, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium), label = "seg")
        Box(
            Modifier.offset(x = x).width(segW).fillMaxHeight()
                .clip(RoundedCornerShape(10.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(10.dp)),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, label ->
                val tint by animateColorAsState(if (i == selected) c.ink else c.inkMuted, label = "segc")
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            if (i != selected) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(i) }
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(label, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1) }
            }
        }
    }
}

@Composable
fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Sp.c
    val bg by animateColorAsState(if (selected) c.brand else c.surface, label = "pillbg")
    val fg by animateColorAsState(if (selected) c.onBrand else c.ink, label = "pillfg")
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).pressable(haptic = true, onClick = onClick)
            .background(bg).border(1.dp, if (selected) c.brand else c.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1) }
}

@Composable
fun SpProgressBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val c = Sp.c
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(800, easing = FastOutSlowInEasing), label = "bar")
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(c.surfaceAlt)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f).clip(CircleShape).background(color))
    }
}

@Composable
fun SpSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Sp.c
    Switch(
        checked = checked, onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedTrackColor = c.brand, checkedThumbColor = c.onBrand,
            uncheckedTrackColor = c.surfaceAlt, uncheckedThumbColor = c.inkMuted, uncheckedBorderColor = c.border,
        ),
    )
}

@Composable
fun SpField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text, error: String? = null, singleLine: Boolean = true,
    leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
) {
    val c = Sp.c
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier.fillMaxWidth(),
        label = { Text(label) }, singleLine = singleLine, isError = error != null,
        supportingText = if (error != null) { { Text(error) } } else null,
        leadingIcon = leading, trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.brand, unfocusedBorderColor = c.border, focusedLabelColor = c.brand,
            unfocusedLabelColor = c.inkMuted, cursorColor = c.brand, focusedTextColor = c.ink, unfocusedTextColor = c.ink,
            errorBorderColor = c.expense, errorLabelColor = c.expense, errorSupportingTextColor = c.expense,
            focusedContainerColor = c.surface, unfocusedContainerColor = c.surface, errorContainerColor = c.surface,
        ),
    )
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val c = Sp.c
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(c.brandSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.brand, modifier = Modifier.size(30.dp))
        }
        Gap(16)
        Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink, textAlign = TextAlign.Center)
        Gap(6)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = c.inkMuted, textAlign = TextAlign.Center)
        if (action != null) { Gap(20); action() }
    }
}

@Composable
fun SkeletonBox(modifier: Modifier, radius: Dp = 18.dp) {
    val t = rememberInfiniteTransition(label = "skeleton")
    val a by t.animateFloat(0.35f, 0.85f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "sk")
    Box(modifier.clip(RoundedCornerShape(radius)).background(Sp.c.surfaceAlt.copy(alpha = a)))
}

@Composable
fun ConfirmDialog(
    title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false,
) {
    val c = Sp.c
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.surface,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink) },
        text = { Text(text, style = MaterialTheme.typography.bodyMedium, color = c.inkMuted) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = if (danger) c.expense else c.brand) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.inkMuted) } },
    )
}

// ---------- transaction row ----------

@Composable
fun TxRow(t: TransactionEntity, cat: CategoryEntity?, cur: CurrencyInfo, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Sp.c
    val income = t.type == TxType.INCOME
    Row(
        modifier.fillMaxWidth().pressable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(cat)
        HGap(12)
        Column(Modifier.weight(1f)) {
            Text(cat?.name ?: "Uncategorised", style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (t.note.isNotBlank()) t.note else dayLabel(t.epochDay),
                style = MaterialTheme.typography.bodySmall, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        HGap(8)
        Text(
            (if (income) "+" else "\u2212") + Money.format(t.amountMinor, cur),
            style = numStyle(17), color = if (income) c.income else c.ink, maxLines = 1,
        )
    }
}

// ---------- feedback ----------

class SpSnackVisuals(
    override val message: String, override val actionLabel: String?, val isError: Boolean,
) : SnackbarVisuals {
    override val withDismissAction = false
    override val duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
}

@Composable
fun SpendzaSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val c = Sp.c
    SnackbarHost(state, modifier) { data: SnackbarData ->
        val v = data.visuals as? SpSnackVisuals
        val err = v?.isError == true
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(c.ink).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (err) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle, null,
                tint = if (err) c.expense.copy(alpha = 0.95f) else c.income, modifier = Modifier.size(20.dp),
            )
            HGap(10)
            Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium, color = c.bg, modifier = Modifier.weight(1f))
            data.visuals.actionLabel?.let { label ->
                TextButton(onClick = { data.performAction() }) { Text(label, color = c.bg, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** Linear blend helper used for icon/label tints in the bottom bar. */
fun blend(a: Color, b: Color, t: Float): Color = lerp(a, b, t.coerceIn(0f, 1f))
