package com.spendza.app

import com.spendza.app.data.*
import com.spendza.app.data.AssistantIntent.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phrasing matrix: each intent is checked against several ways of asking for it. */
class AssistantIntentTest {
    private val f = AssistantFixture

    private fun expect(intent: AssistantIntent, vararg questions: String) {
        val wrong = questions.mapNotNull { q ->
            val u = Assistant.classify(q, f.input)
            val got = if (u.score < Intents.ACCEPT) UNKNOWN else u.intent
            if (got == intent) null else "[$q] -> $got (${u.intent} ${u.score})"
        }
        assertTrue("$intent: " + wrong.joinToString("; "), wrong.isEmpty())
    }

    @Test fun phrasingsIncomeTotal() = expect(INCOME_TOTAL, "How much did I earn this month?", "what is my income", "how much salary did I receive", "total earnings last month", "show my incom")

    @Test fun phrasingsIncomeCompare() = expect(INCOME_COMPARE, "Compare my income with last month", "did I earn more than last month", "is my income higher than last month", "income this month vs last month")

    @Test fun phrasingsIncomeAndExpense() = expect(INCOME_AND_EXPENSE, "income and expenses this month", "how much did I earn and spend", "show income vs spending", "income versus expenses")

    @Test fun phrasingsExpenseTotal() = expect(EXPENSE_TOTAL, "How much did I spend this month?", "total expenses", "ttl exp", "how much have I spent", "my spnet last week", "what are my expences this mnth")

    @Test fun phrasingsExpenseWhere() = expect(EXPENSE_WHERE, "Where does my money go?", "where did my money go last month", "show my spending by category", "category wise breakdown")

    @Test fun phrasingsExpenseUnusual() = expect(EXPENSE_UNUSUAL, "Am I spending more than usual?", "is my spending unusual", "did I spend more than normal this month", "is this month higher than usual")

    @Test fun phrasingsExpenseAvg() = expect(EXPENSE_AVG, "What is my average monthly spending?", "avg monthly expense", "average spend per day", "how much do I typically spend a month")

    @Test fun phrasingsExpenseHighestMonth() = expect(EXPENSE_HIGHEST_MONTH, "What was my highest spending month?", "which month did I spend the most", "most expensive month", "in which month were expenses highest")

    @Test fun phrasingsCategorySpend() = expect(CATEGORY_SPEND, "How much did I spend on food?", "food expenses last month", "how much on foood", "spending on pet care", "what did I spend on fitness")

    @Test fun phrasingsCategoryTop() = expect(CATEGORY_TOP, "What is my biggest expense category?", "which category do I spend the most on", "top spending category", "where do I spend the most")

    @Test fun phrasingsCategoryCompare() = expect(CATEGORY_COMPARE, "Compare food spending with last month", "is my shopping higher than last month", "transport this month vs last month", "did food go up compared to last month")

    @Test fun phrasingsCategoryIncrease() = expect(CATEGORY_INCREASE, "Which category increased the most?", "what category went up", "which expenses grew the most", "biggest increase in spending")

    @Test fun phrasingsCategoryReduce() = expect(CATEGORY_REDUCE, "Which category can I reduce?", "where can I cut down", "what should I spend less on", "how can I reduce my expenses")

    @Test fun phrasingsCanSave() = expect(CAN_SAVE, "How much can I save?", "how much can I save every month", "what can I save", "savings potential")

    @Test fun phrasingsMoneyLeft() = expect(MONEY_LEFT, "How much money is left after expenses and EMIs?", "what is left this month", "how much do I have left after bills", "money remaining after expenses")

    @Test fun phrasingsSavingsRecorded() = expect(SAVINGS_RECORDED, "How much did I save last month?", "how much have I saved", "my savings last month", "how much did I invest")

    @Test fun phrasingsSavingsEnough() = expect(SAVINGS_ENOUGH, "Am I saving enough?", "is my savings rate good", "do I save enough", "what is my savings rate")

    @Test fun phrasingsKeepAside() = expect(KEEP_ASIDE, "How much should I keep aside?", "how big should my emergency fund be", "how much to set aside for emergencies", "how much should I save every month")

    @Test fun phrasingsSaveFuture() = expect(SAVE_FUTURE, "How much will I save in 6 months?", "how much can I save in a year", "how much could I save by next year", "savings after 12 months")

    @Test fun phrasingsMoneyBalance() = expect(MONEY_BALANCE, "What is my balance?", "current balance", "show my balance", "balanc")

    @Test fun phrasingsBudgetStatus() = expect(BUDGET_STATUS, "Am I within my budget?", "am I over budget", "bgt status", "how is my budget")

    @Test fun phrasingsBudgetRemaining() = expect(BUDGET_REMAINING, "How much budget is remaining?", "budget left", "remaining budget", "how much of my budget is left")

    @Test fun phrasingsBudgetCategoryExceeded() = expect(BUDGET_CATEGORY_EXCEEDED, "Which category exceeded its budget?", "which categories are over budget", "category budget status", "did any category cross its budget")

    @Test fun phrasingsDailyLimit() = expect(DAILY_LIMIT, "How much can I spend daily?", "what is my daily limit", "how much can I spend per day", "daily spending limit")

    @Test fun phrasingsWhatifReduce() = expect(WHATIF_REDUCE, "What if I reduce spending by 5000?", "what happens if I spend 10% less", "if I cut my expenses by 2k", "what if I reduce my spending")

    @Test fun phrasingsTxLast() = expect(TX_LAST, "What was my last transaction?", "latest expense", "last thing I bought", "when did I last spend")

    @Test fun phrasingsTxBiggest() = expect(TX_BIGGEST, "What was my biggest expense?", "largest transaction this month", "highest single purchase", "most expensive thing I bought")

    @Test fun phrasingsTxRecent() = expect(TX_RECENT, "Show my recent expenses", "recent transactions", "list latest transactions", "show last 5 transactions")

    @Test fun phrasingsTxListPeriod() = expect(TX_LIST_PERIOD, "Show expenses from yesterday", "what did I buy today", "list transactions for last week", "what did I spend on yesterday")

    @Test fun phrasingsTxCount() = expect(TX_COUNT, "How many transactions did I make this month?", "number of expenses last week", "transaction count", "how many purchases")

    @Test fun phrasingsSubsCost() = expect(SUBS_COST, "How much do my subscriptions cost?", "subscription cost per month", "how much do I pay for subscriptions", "how much is netflix")

    @Test fun phrasingsSubsList() = expect(SUBS_LIST, "List my subscriptions", "what subscriptions do I have", "show my subscriptions", "active subscriptions")

    @Test fun phrasingsSubsTop() = expect(SUBS_TOP, "Which subscription costs the most?", "most expensive subscription", "biggest subscription", "costliest subscription")

    @Test fun phrasingsSubsNext() = expect(SUBS_NEXT, "What is due next month?", "which subscriptions renew next month", "upcoming payments next month", "what do I need to pay next month")

    @Test fun phrasingsSubsAnnual() = expect(SUBS_ANNUAL, "How much do subscriptions cost per year?", "annual subscription cost", "yearly subscriptions total", "subscriptions in a year")

    @Test fun phrasingsLoanCount() = expect(LOAN_COUNT, "How many loans do I have?", "number of loans", "how many EMIs am I paying", "count my loans")

    @Test fun phrasingsLoanOutstanding() = expect(LOAN_OUTSTANDING, "How much debt do I have?", "total outstanding", "how much do I owe", "loan balance")

    @Test fun phrasingsLoanEmiMonthly() = expect(LOAN_EMI_MONTHLY, "How much EMI do I pay monthly?", "total emi per month", "what is my car loan emi", "monthly emis")

    @Test fun phrasingsLoanFinish() = expect(LOAN_FINISH, "When will my last EMI finish?", "when does my car loan end", "when will the home loan be paid off", "loan end date")

    @Test fun phrasingsLoanRemaining() = expect(LOAN_REMAINING, "How many EMIs are left?", "remaining installments", "how many payments left on my car loan", "emis remaining")

    @Test fun phrasingsDebtFree() = expect(DEBT_FREE, "How long until I am debt-free?", "when will I be debtfree", "debt free date", "how soon can I be free of debt")

    @Test fun phrasingsLoanPriority() = expect(LOAN_PRIORITY, "Which loan should I pay first?", "which loan to close first", "avalanche or snowball", "which debt should I clear first")

    @Test fun phrasingsLoanInterest() = expect(LOAN_INTEREST, "How much interest will I pay?", "total interest on my loans", "interest remaining", "how much interest am I paying")

    @Test fun phrasingsLoanExtra() = expect(LOAN_EXTRA, "What if I pay 2000 extra every month?", "pay 5k more towards loans each month", "if I add 3000 to my emi every month", "extra payment of 1000 monthly")

    @Test fun phrasingsLoanLump() = expect(LOAN_LUMP, "What if I make a one-time payment of 2 lakh?", "lump sum of 50000 on my loan", "if I prepay 1 lakh", "one time prepayment of 75000")

    @Test fun phrasingsLoanChangeEmi() = expect(LOAN_CHANGE_EMI, "What if my EMI was 25000?", "what if I change my emi to 15000", "if my car loan emi is 12000", "what happens if emi becomes 30000")

    @Test fun phrasingsLoanFaster() = expect(LOAN_FASTER, "How can I clear my debt faster?", "how much faster can I repay by paying more", "ways to close loans early", "pay off loans sooner")

    @Test fun phrasingsAffordNew() = expect(AFFORD_NEW, "Can I afford a new EMI of 5000?", "can I afford another loan of 3000 a month", "is a 10000 emi affordable", "can I take a new loan with 8000 emi")

    @Test fun phrasingsLoanQuote() = expect(LOAN_QUOTE, "EMI for 5 lakh at 10% for 3 years", "what would the emi be for 2 lakh at 12% for 24 months", "calculate emi for 10 lakh at 9% for 5 years", "emi on 50000 at 15% for 12 months")

    @Test fun phrasingsCommitted() = expect(COMMITTED, "How much of my income is already committed?", "fixed commitments every month", "how much is committed", "my fixed obligations")

    @Test fun phrasingsEmiShare() = expect(EMI_SHARE, "How much of my income goes towards EMIs?", "what percent of salary goes to emi", "emi to income ratio", "share of income spent on loans")

    @Test fun phrasingsHealthScore() = expect(HEALTH_SCORE, "How healthy are my finances?", "financial health score", "rate my finances", "how am I doing financially")

    @Test fun phrasingsHealthTooMuch() = expect(HEALTH_TOO_MUCH, "Am I spending too much?", "do I spend too much", "am I overspending", "is my spending too high")

    @Test fun phrasingsHealthImprove() = expect(HEALTH_IMPROVE, "How can I improve my finances?", "give me money advice", "how to manage money better", "tips to improve my financial health")

    @Test fun phrasingsHealthProblem() = expect(HEALTH_PROBLEM, "What is my biggest money problem?", "what is wrong with my finances", "biggest financial issue", "what should worry me")

    @Test fun phrasingsHealthSummary() = expect(HEALTH_SUMMARY, "Give me a summary of my finances", "financial summary", "overview of my money", "summarize this month")

    @Test fun phrasingsForecastSpend() = expect(FORECAST_SPEND, "How much will I spend this month?", "predict my expenses", "expected spending by month end", "forecast my spending")

    @Test fun phrasingsForecastLeft() = expect(FORECAST_LEFT, "How much will I have left at month end?", "how much money will remain by end of month", "projected savings at month end", "will I have money left at the end of the month")

    @Test fun phrasingsForecastBudget() = expect(FORECAST_BUDGET, "Will I exceed my budget?", "am I going to cross my budget", "will I stay within budget this month", "am I on track with my budget")

    @Test fun phrasingsCompareMonths() = expect(COMPARE_MONTHS, "Compare this month with last month", "this month vs last month", "how does this month compare", "did I spend more this month than last month")

    @Test fun phrasingsWhatifIncome() = expect(WHATIF_INCOME, "What happens if my income increases by 10000?", "if my salary becomes 80000", "what if I earn 20% more", "what if my income drops by 5000")

    @Test fun phrasingsHelp() = expect(HELP, "help", "what can you do", "what can I ask")

    @Test fun phrasingsGreeting() = expect(GREETING, "hi", "hello", "good morning")

    @Test fun phrasingsUnknown() = expect(UNKNOWN, "write me a poem", "what is the capital of France", "tell me a joke", "what is the bank interest rate", "", "who won the match yesterday")

}
