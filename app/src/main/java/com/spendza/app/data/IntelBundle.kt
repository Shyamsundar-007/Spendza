package com.spendza.app.data

/** Everything the Intelligence screen shows, computed in one pass so the UI can build it off the main thread. */
data class IntelBundle(
    val health: HealthScore,
    val daily: DailyLimit,
    val prediction: Prediction,
    val alerts: List<CategoryAlert>,
    val unusual: UnusualResult,
    val recurring: List<RecurringCandidate>,
    val tips: List<SavingTip>,
    val insights: List<CategoryInsight>,
    val weekly: Report,
    val monthly: Report,
    val activeLoans: Int,
    val outstandingMinor: Long,
    val debtPlan: DebtPlan?,
)

object IntelBundleBuilder {
    fun build(i: IntelInput, dismissed: Set<String>): IntelBundle {
        val active = i.loans.filter { it.status == LoanStatus.ACTIVE }
        return IntelBundle(
            health = Intelligence.healthScore(i),
            daily = Intelligence.dailyLimit(i),
            prediction = Intelligence.prediction(i),
            alerts = Intelligence.categoryAlerts(i),
            unusual = Intelligence.unusualSpending(i),
            recurring = Intelligence.recurringCandidates(i, dismissed),
            tips = Intelligence.savingsOpportunities(i),
            insights = Intelligence.categoryInsights(i),
            weekly = Intelligence.weeklyReport(i),
            monthly = Intelligence.monthlyReport(i),
            activeLoans = active.size,
            outstandingMinor = active.sumOf { it.outstandingMinor },
            debtPlan = if (active.isEmpty()) null else DebtPlanner.plan(active.map { it.toInput() }, i.todayDay),
        )
    }
}

/** One line in the Assistant conversation: either the user's question or the assistant's structured reply. */
data class ChatMsg(val id: Long, val fromUser: Boolean, val text: String = "", val reply: AssistantReply? = null)
