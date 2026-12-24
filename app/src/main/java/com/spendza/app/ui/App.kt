package com.spendza.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.spendza.app.AppViewModel
import com.spendza.app.data.AssistantContext
import com.spendza.app.data.Currencies
import com.spendza.app.data.IntelInput
import com.spendza.app.data.Prefs
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import com.spendza.app.ui.screens.AnalyticsScreen
import com.spendza.app.ui.screens.AssistantScreen
import com.spendza.app.ui.screens.BackHeader
import com.spendza.app.ui.screens.IntelligenceScreen
import com.spendza.app.ui.screens.BudgetsScreen
import com.spendza.app.ui.screens.CategoriesScreen
import com.spendza.app.ui.screens.HomeScreen
import com.spendza.app.ui.screens.OnboardingScreen
import com.spendza.app.ui.screens.RecurringScreen
import com.spendza.app.ui.screens.EmiScreen
import com.spendza.app.ui.screens.SettingsScreen
import com.spendza.app.ui.screens.SubscriptionsScreen
import com.spendza.app.ui.screens.TransactionsScreen
import java.time.LocalDate

enum class AppTab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Outlined.Home),
    TRANSACTIONS("transactions", "Transactions", Icons.Outlined.ReceiptLong),
    ANALYTICS("analytics", "Analytics", Icons.Outlined.Insights),
    BUDGETS("budgets", "Budgets", Icons.Outlined.DonutLarge),
    INTELLIGENCE("intelligence", "Intelligence", Icons.Outlined.Lightbulb),
}

sealed interface SheetTarget {
    data class Add(val type: TxType, val draft: TxDraft? = null) : SheetTarget
    data class Edit(val t: TransactionEntity, val draft: TxDraft? = null) : SheetTarget
    data class Detail(val t: TransactionEntity) : SheetTarget
}

private const val ROUTE_CATEGORIES = "categories?kind={kind}"
private fun categoriesRoute(kind: TxType) = "categories?kind=" + kind.name
private const val ROUTE_RECURRING = "recurring"
private const val ROUTE_SUBS = "subscriptions"
private const val ROUTE_EMIS = "emis"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_ASSISTANT = "assistant"

@Composable
private fun SpendzaBottomBar(current: String?, onSelect: (AppTab) -> Unit) {
    val c = Sp.c
    Column(Modifier.background(c.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(Modifier.navigationBarsPadding().height(64.dp).padding(horizontal = 4.dp)) {
            AppTab.entries.forEach { tab ->
                val sel = current == tab.route
                val a by animateFloatAsState(if (sel) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), label = "tab")
                Column(
                    Modifier.weight(1f).fillMaxHeight().pressable(haptic = true) { onSelect(tab) },
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(Modifier.width(26.dp + 30.dp * a).height(30.dp).clip(CircleShape).background(c.brandSoft.copy(alpha = a)))
                        Icon(tab.icon, tab.label, tint = blend(c.inkMuted, c.brand, a), modifier = Modifier.size(22.dp))
                    }
                    Text(
                        tab.label, style = MaterialTheme.typography.labelSmall,
                        color = blend(c.inkMuted, c.ink, a), maxLines = 1, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AddFab(onClick: () -> Unit) {
    val c = Sp.c
    Box(
        Modifier.size(58.dp).pressable(haptic = true, onClick = onClick)
            .shadow(5.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(c.brand),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Add, "Add transaction", tint = c.onBrand, modifier = Modifier.size(28.dp)) }
}

@Composable
fun SpendzaApp(vm: AppViewModel, onSetLock: (Boolean) -> Unit) {
    val c = Sp.c
    val cats by vm.categories.collectAsStateWithLifecycle()
    val txs by vm.transactions.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val recurring by vm.recurring.collectAsStateWithLifecycle()
    val subs by vm.subscriptions.collectAsStateWithLifecycle()
    val subPays by vm.subscriptionPayments.collectAsStateWithLifecycle()
    val loans by vm.loans.collectAsStateWithLifecycle()
    val loanPays by vm.loanPayments.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val month by vm.month.collectAsStateWithLifecycle()
    val linked = remember(subPays, loanPays) {
        (loanPays.orEmpty().mapNotNull { it.transactionId } + subPays.orEmpty().mapNotNull { it.transactionId }).toSet()
    }
    val p: Prefs = prefs ?: Prefs()
    val cur = Currencies.INR

    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    val isTab = AppTab.entries.any { it.route == current }
    val snack = remember { SnackbarHostState() }
    val haptic = LocalHapticFeedback.current
    var sheet by vm.sheet
    // Set when the Add tile sends the user to Categories; going back reopens the sheet with the form as they left it.
    var returnTo by vm.returnTo
    LaunchedEffect(current) {
        val back = returnTo
        if (back != null && AppTab.entries.any { it.route == current }) { sheet = back; returnTo = null }
    }

    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            haptic.performHapticFeedback(if (e.isError) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
            val result = snack.showSnackbar(SpSnackVisuals(e.message, e.actionLabel, e.isError))
            if (result == SnackbarResult.ActionPerformed) e.action?.invoke()
        }
    }

    fun goTab(tab: AppTab) {
        if (tab.route != current) {
            nav.navigate(tab.route) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Scaffold(
            containerColor = c.bg,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SpendzaSnackbarHost(snack) },
            bottomBar = {
                AnimatedVisibility(isTab, enter = slideInVertically(tween(260)) { it } + fadeIn(), exit = slideOutVertically(tween(200)) { it } + fadeOut()) {
                    SpendzaBottomBar(current, ::goTab)
                }
            },
            floatingActionButton = {
                AnimatedVisibility(
                    isTab && current != AppTab.INTELLIGENCE.route,
                    enter = scaleIn(spring(dampingRatio = 0.6f)) + fadeIn(), exit = scaleOut(tween(150)) + fadeOut(tween(150)),
                ) { AddFab { sheet = SheetTarget.Add(TxType.EXPENSE) } }
            },
        ) { pad ->
            NavHost(
                nav, startDestination = AppTab.HOME.route,
                modifier = Modifier.padding(bottom = pad.calculateBottomPadding()).statusBarsPadding(),
                enterTransition = { fadeIn(tween(280)) + slideInVertically(tween(280, easing = FastOutSlowInEasing)) { it / 40 } },
                exitTransition = { fadeOut(tween(120)) },
                popEnterTransition = { fadeIn(tween(240)) },
                popExitTransition = { fadeOut(tween(120)) },
            ) {
                composable(AppTab.HOME.route) {
                    HomeScreen(
                        txs, cats, budgets, cur, month, { vm.month.value = it }, subs, loans, linked,
                        onOpenTx = { sheet = SheetTarget.Detail(it) },
                        onSeeAll = { goTab(AppTab.TRANSACTIONS) },
                        onSeeAnalytics = { goTab(AppTab.ANALYTICS) },
                        onSettings = { nav.navigate(ROUTE_SETTINGS) },
                        onIntelligence = { goTab(AppTab.INTELLIGENCE) },
                        onSubscriptions = { nav.navigate(ROUTE_SUBS) },
                        onEmis = { nav.navigate(ROUTE_EMIS) },
                        onAdd = { sheet = SheetTarget.Add(TxType.EXPENSE) },
                    )
                }
                composable(AppTab.TRANSACTIONS.route) {
                    TransactionsScreen(
                        txs, cats, cur,
                        onOpen = { sheet = SheetTarget.Detail(it) },
                        onDelete = { vm.deleteTransaction(it) },
                        onAdd = { sheet = SheetTarget.Add(TxType.EXPENSE) },
                    )
                }
                composable(AppTab.ANALYTICS.route) { AnalyticsScreen(txs, cats, cur) }
                composable(AppTab.BUDGETS.route) {
                    BudgetsScreen(
                        txs, cats, budgets, cur, month, { vm.month.value = it },
                        onSet = { id, m -> vm.setBudget(id, m) }, onClear = { vm.clearBudget(it) },
                        warnPct = p.warnPct,
                    )
                }
                composable(AppTab.INTELLIGENCE.route) {
                    IntelligenceScreen(
                        txs, cats, budgets, subs, loans, linked, p,
                        onWarnPct = { vm.setWarnPct(it) },
                        onConfirm = { vm.confirmRecurring(it) },
                        onDismiss = { vm.dismissRecurring(it) },
                        onAssistant = { nav.navigate(ROUTE_ASSISTANT) },
                        onSubscriptions = { nav.navigate(ROUTE_SUBS) },
                        onEmis = { nav.navigate(ROUTE_EMIS) },
                    )
                }
                composable(
                    ROUTE_SETTINGS,
                    enterTransition = { slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 5 } + fadeIn(tween(300)) },
                    popExitTransition = { slideOutHorizontally(tween(260)) { it / 5 } + fadeOut(tween(220)) },
                ) {
                    Column(Modifier.navigationBarsPadding()) {
                        BackHeader("Settings") { nav.popBackStack() }
                        SettingsScreen(
                            vm, p, hasSamples = txs?.any { it.isSample } == true,
                            onCategories = { nav.navigate(categoriesRoute(TxType.EXPENSE)) },
                            onRecurring = { nav.navigate(ROUTE_RECURRING) },
                            onSubscriptions = { nav.navigate(ROUTE_SUBS) },
                            onEmis = { nav.navigate(ROUTE_EMIS) },
                            onSetLock = onSetLock,
                        )
                    }
                }
                composable(
                    ROUTE_ASSISTANT,
                    enterTransition = { slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 5 } + fadeIn(tween(300)) },
                    popExitTransition = { slideOutHorizontally(tween(260)) { it / 5 } + fadeOut(tween(220)) },
                ) {
                    val chat by vm.chat.collectAsStateWithLifecycle()
                    val ready = txs != null && cats != null && budgets != null && subs != null && loans != null &&
                        subPays != null && loanPays != null
                    Box(Modifier.navigationBarsPadding()) {
                        AssistantScreen(
                            chat, ready,
                            onAsk = { q ->
                                val t = txs; val ct = cats; val bu = budgets; val su = subs; val lo = loans
                                val lp = loanPays; val sp = subPays
                                if (t != null && ct != null && bu != null && su != null && lo != null && lp != null && sp != null) {
                                    vm.ask(q, AssistantContext(IntelInput(t, ct, bu, su, lo, LocalDate.now(), p.warnPct), lp, sp))
                                }
                            },
                            onClear = { vm.clearChat() }, onBack = { nav.popBackStack() },
                        )
                    }
                }
                composable(
                    ROUTE_CATEGORIES,
                    arguments = listOf(navArgument("kind") { type = NavType.StringType; defaultValue = TxType.EXPENSE.name }),
                    enterTransition = { slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 5 } + fadeIn(tween(300)) },
                    popExitTransition = { slideOutHorizontally(tween(260)) { it / 5 } + fadeOut(tween(220)) },
                ) { entry ->
                    Box(Modifier.navigationBarsPadding()) {
                        CategoriesScreen(
                            cats, txs, cur,
                            initialKind = if (entry.arguments?.getString("kind") == TxType.INCOME.name) TxType.INCOME else TxType.EXPENSE,
                            onBack = { nav.popBackStack() },
                            onSave = { vm.saveCategory(it) }, onDelete = { vm.deleteCategory(it) },
                        )
                    }
                }
                composable(
                    ROUTE_RECURRING,
                    enterTransition = { slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 5 } + fadeIn(tween(300)) },
                    popExitTransition = { slideOutHorizontally(tween(260)) { it / 5 } + fadeOut(tween(220)) },
                ) {
                    Box(Modifier.navigationBarsPadding()) {
                        RecurringScreen(
                            recurring, cats, cur, onBack = { nav.popBackStack() },
                            onToggle = { r, on -> vm.setRecurringActive(r, on) }, onDelete = { vm.deleteRecurring(it) },
                        )
                    }
                }
                composable(
                    ROUTE_SUBS,
                    enterTransition = { slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 5 } + fadeIn(tween(300)) },
                    popExitTransition = { slideOutHorizontally(tween(260)) { it / 5 } + fadeOut(tween(220)) },
                ) {
                    Box(Modifier.navigationBarsPadding()) {
                        SubscriptionsScreen(
                            subs, subPays, cats, onBack = { nav.popBackStack() },
                            onSave = { vm.saveSubscription(it) }, onPay = { vm.markSubscriptionPaid(it) },
                            onStatus = { id, st -> vm.setSubscriptionStatus(id, st) }, onDelete = { vm.deleteSubscription(it) },
                            onReminder = { s, on -> vm.setSubscriptionReminder(s, on) },
                        )
                    }
                }
                composable(
                    ROUTE_EMIS,
                    enterTransition = { slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 5 } + fadeIn(tween(300)) },
                    popExitTransition = { slideOutHorizontally(tween(260)) { it / 5 } + fadeOut(tween(220)) },
                ) {
                    Box(Modifier.navigationBarsPadding()) {
                        EmiScreen(
                            loans, loanPays, cats, onBack = { nav.popBackStack() },
                            onSave = { vm.saveLoan(it) }, onPay = { vm.payLoan(it) },
                            onClose = { vm.closeLoan(it) }, onDelete = { vm.deleteLoan(it) },
                            onReminder = { l, on -> vm.setLoanReminder(l, on) },
                        )
                    }
                }
            }
        }

        when (val s = sheet) {
            is SheetTarget.Add -> TransactionSheet(
                initial = null, defaultType = s.type, categories = cats ?: emptyList(), cur = cur,
                onDismiss = { sheet = null }, onSave = { t, f -> vm.saveTransaction(t, f) },
                draft = s.draft,
                onAddCategory = { d -> returnTo = SheetTarget.Add(d.type, d); nav.navigate(categoriesRoute(d.type)) },
            )
            is SheetTarget.Edit -> TransactionSheet(
                initial = s.t, defaultType = s.t.type, categories = cats ?: emptyList(), cur = cur,
                onDismiss = { sheet = null }, onSave = { t, f -> vm.saveTransaction(t, f) },
                draft = s.draft,
                onAddCategory = { d -> returnTo = SheetTarget.Edit(s.t, d); nav.navigate(categoriesRoute(d.type)) },
            )
            is SheetTarget.Detail -> TransactionDetailSheet(
                t = s.t, cat = cats?.firstOrNull { it.id == s.t.categoryId }, cur = cur,
                onEdit = { sheet = SheetTarget.Edit(s.t) }, onDelete = { vm.deleteTransaction(s.t) },
                onDismiss = { sheet = null },
            )
            null -> Unit
        }

        AnimatedVisibility(
            prefs != null && !p.onboarded && cats != null, enter = fadeIn(), exit = fadeOut(tween(350)),
        ) { OnboardingScreen { vm.finishOnboarding() } }
    }
}
