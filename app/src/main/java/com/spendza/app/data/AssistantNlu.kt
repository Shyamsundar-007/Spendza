package com.spendza.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

// ---------------------------------------------------------------- periods

enum class PeriodKind { DAY, WEEK, MONTH, YEAR, DAYS, ALL }

data class Period(val from: Long, val to: Long, val label: String, val kind: PeriodKind) {
    val days: Int get() = (to - from + 1).coerceAtMost(100_000L).toInt()
}

object Periods {
    fun monthName(ym: YearMonth, now: YearMonth) =
        ym.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + if (ym.year != now.year) " " + ym.year else ""

    fun month(ym: YearMonth, today: LocalDate): Period {
        val cur = YearMonth.from(today)
        val (a, b) = Stats.monthBounds(ym)
        val label = when (ym) { cur -> "this month"; cur.minusMonths(1) -> "last month"; else -> monthName(ym, cur) }
        return Period(a, b, label, PeriodKind.MONTH)
    }

    fun day(d: LocalDate, today: LocalDate): Period {
        val label = when (d) { today -> "today"; today.minusDays(1) -> "yesterday"; else -> d.dayOfMonth.toString() + " " + d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
        return Period(d.toEpochDay(), d.toEpochDay(), label, PeriodKind.DAY)
    }

    fun weekOf(d: LocalDate, today: LocalDate): Period {
        val start = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val thisStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val label = when (start) { thisStart -> "this week"; thisStart.minusWeeks(1) -> "last week"; else -> "the week of " + start.dayOfMonth + " " + start.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
        return Period(start.toEpochDay(), start.plusDays(6).toEpochDay(), label, PeriodKind.WEEK)
    }

    fun year(y: Int, today: LocalDate): Period {
        val label = when (y) { today.year -> "this year"; today.year - 1 -> "last year"; else -> y.toString() }
        return Period(LocalDate.of(y, 1, 1).toEpochDay(), LocalDate.of(y, 12, 31).toEpochDay(), label, PeriodKind.YEAR)
    }

    fun lastDays(n: Int, today: LocalDate, label: String? = null) =
        Period(today.toEpochDay() - n + 1, today.toEpochDay(), label ?: "the last $n days", PeriodKind.DAYS)

    fun all(today: LocalDate) = Period(0L, today.toEpochDay() + 36_500, "all time", PeriodKind.ALL)

    /** The period of the same kind immediately before [p], or null when there is none (all time). */
    fun previous(p: Period, today: LocalDate): Period? = when (p.kind) {
        PeriodKind.DAY -> day(LocalDate.ofEpochDay(p.from - 1), today).let { if (p.from == today.toEpochDay()) it else it.copy(label = "the day before") }
        PeriodKind.WEEK -> weekOf(LocalDate.ofEpochDay(p.from - 7), today).let { if (p.label == "this week") it else it.copy(label = "the week before") }
        PeriodKind.MONTH -> month(YearMonth.from(LocalDate.ofEpochDay(p.from)).minusMonths(1), today).let { if (p.label == "this month") it else it.copy(label = "the month before") }
        PeriodKind.YEAR -> year(LocalDate.ofEpochDay(p.from).year - 1, today).let { if (p.label == "this year") it else it.copy(label = "the year before") }
        PeriodKind.DAYS -> { val n = p.days; Period(p.from - n, p.from - 1, "the $n days before", PeriodKind.DAYS) }
        PeriodKind.ALL -> null
    }
}

// ---------------------------------------------------------------- intents

enum class AssistantIntent {
    INCOME_TOTAL, INCOME_COMPARE, EXPENSE_TOTAL, EXPENSE_WHERE, EXPENSE_UNUSUAL, EXPENSE_AVG, EXPENSE_HIGHEST_MONTH,
    CATEGORY_SPEND, CATEGORY_TOP, CATEGORY_COMPARE, CATEGORY_INCREASE, CATEGORY_REDUCE,
    CAN_SAVE, MONEY_LEFT, SAVINGS_RECORDED, SAVINGS_ENOUGH, KEEP_ASIDE, SAVE_FUTURE, MONEY_BALANCE,
    BUDGET_STATUS, BUDGET_REMAINING, BUDGET_CATEGORY_EXCEEDED, DAILY_LIMIT, WHATIF_REDUCE,
    TX_LAST, TX_BIGGEST, TX_RECENT, TX_LIST_PERIOD, TX_COUNT,
    SUBS_COST, SUBS_LIST, SUBS_TOP, SUBS_NEXT, SUBS_ANNUAL,
    LOAN_COUNT, LOAN_OUTSTANDING, LOAN_EMI_MONTHLY, LOAN_FINISH, LOAN_REMAINING, DEBT_FREE, LOAN_PRIORITY, LOAN_INTEREST,
    LOAN_EXTRA, LOAN_LUMP, LOAN_CHANGE_EMI, LOAN_FASTER, AFFORD_NEW, LOAN_QUOTE, HYPOTHETICAL, COMMITTED, EMI_SHARE,
    HEALTH_SCORE, HEALTH_TOO_MUCH, HEALTH_IMPROVE, HEALTH_PROBLEM, HEALTH_SUMMARY,
    FORECAST_SPEND, FORECAST_LEFT, FORECAST_BUDGET, COMPARE_MONTHS, WHATIF_INCOME,
    INCOME_AND_EXPENSE, HELP, GREETING, UNKNOWN,
}

data class Parsed(
    val raw: String,
    val clean: String,
    val concepts: Set<String>,
    val period: Period?,
    val amounts: List<Long>,
    val rate: Double?,
    val horizonMonths: Int?,
    val category: CategoryEntity?,
    val unknownTopic: String?,
    val loan: LoanEntity?,
    val subscription: SubscriptionEntity?,
    val pronoun: Boolean,
    val wordCount: Int,
)

data class Understanding(
    val intent: AssistantIntent,
    val score: Double,
    val parsed: Parsed,
    val alternatives: List<Pair<AssistantIntent, Double>>,
)

// ---------------------------------------------------------------- lexicon

object Lex {
    private fun words(concept: String, list: String) = list.split(' ').filter { it.isNotEmpty() }.map { it to concept }

    val WORDS: Map<String, String> = listOf(
        words("spend", "buy buying bought spnd spnt spndng spend spent spending expense expenses expenditure expenditures outgoing outgoings outflow outflows burn expend splurge splurged exp exps"),
        words("over spend toomuch", "overspend overspent overspending overspends"),
        words("income", "earn earned earning earnings earns income incomes salary salaries wage wages paycheck paycheque revenue received receive receipts inflow inflows credited stipend inc"),
        words("save", "save saving savings saves saver"),
        words("savedpast", "saved invest invested investments"),
        words("left", "left remain remains remaining remainder leftover leftovers spare surplus unspent disposable"),
        words("afterw", "after post net"),
        words("loan", "loan loans debt debts borrow borrowed borrowing owe owed owing liability liabilities mortgage lender lenders"),
        words("emi", "emi emis installment installments instalment instalments"),
        words("subs", "subscription subscriptions subscribed subs sub subscribe membership memberships recurring ott"),
        words("budget", "budget budgets budgeted budgeting bgt bdgt"),
        words("limit", "limit limits cap allowance allowed"),
        words("category", "category categories cat cats"),
        words("txn", "transaction transactions txn txns purchase purchases entry entries record records trans"),
        words("big", "biggest largest highest top maximum max greatest priciest costliest"),
        words("small", "smallest lowest cheapest least minimum min"),
        words("recent", "latest recent newest last"),
        words("compare", "compare compared comparing comparison versus vs against difference differ than"),
        words("more", "more higher rise rose risen grew grown growth bigger greater jump jumped spike spiked up"),
        words("more increase", "increase increased increases raise raised hike hikes"),
        words("less", "less lower decrease decreased drop dropped decline fewer down smaller"),
        words("reduce", "reduce reduced reducing cut cutting trim curb lessen minimise minimize"),
        words("extra", "extra additional topup add adding"),
        words("extra prepay", "prepay prepayment prepaying"),
        words("afford", "afford affordable"),
        words("should", "should ought"),
        words("can", "can could able possible"),
        words("forecast", "will might forecast predict prediction projected projection project expect expected estimate estimated estimation likely probably gonna"),
        words("when", "when"),
        words("where", "where"),
        words("go", "go goes going gone went"),
        words("over", "exceed exceeded exceeding exceeds beyond cross crosses crossed overshoot overshot over"),
        words("within", "within under inside below"),
        words("enough", "enough sufficient adequate adequately"),
        words("interest", "interest interests"),
        words("outstanding", "outstanding principal pending"),
        words("balance", "balance balances bal"),
        words("finish", "finish finished finishes end ends ending complete completed completion done"),
        words("priority", "first priority prioritise prioritize"),
        words("repay", "repay repaying repayment repayments repaid"),
        words("pay", "pay paying paid payment payments"),
        words("cost", "cost costs costing"),
        words("healthq", "healthy healthier"),
        words("finance", "finance finances financial financially"),
        words("summary", "summary summarise summarize overview snapshot recap review report"),
        words("problem", "problem problems issue issues worry concern weakness trouble wrong risk risks danger"),
        words("improve", "improve improvement improvements better fix advice advise tips tip suggest suggestions suggestion"),
        words("avg", "usual usually normally typical typically average avg mean regular ordinary"),
        words("total", "total totals overall altogether combined entire sum tot ttl"),
        words("unusual", "unusual abnormal unusually"),
        words("daily", "daily"),
        words("monthly", "monthly"),
        words("annual", "annual annually yearly"),
        words("monthw", "month months mnth mnths mth mths"),
        words("faster", "faster quicker sooner speed shorten earlier early"),
        words("committed", "committed commitments commitment obligations obligation"),
        words("payoff", "payoff settle"),
        words("lump", "lump lumpsum"),
        words("show", "show list display give tell see view"),
        words("did", "did"),
        words("howmany", "count counts"),
        words("greet", "hi hello hey hii namaste"),
        words("help", "help"),
        words("strategy", "avalanche snowball"),
        words("category breakdownw", "breakdown"),
        words("personal", "my me mine i we our myself am"),
        words("year", "yr yrs"),
    ).flatten().toMap()

    private val PLURAL_TXN = setOf("transactions", "txns", "purchases", "entries", "expenses", "exps", "records", "payments")

    private val PHRASES: List<Pair<Regex, String>> = listOf<Pair<String, String>>(
        "came in" to "income", "coming in" to "income", "come in" to "income", "money in" to "income", "take home" to "income", "pay check" to "income",
        "money out" to "spend",
        "set aside" to "keepaside", "put aside" to "keepaside", "keep aside" to "keepaside", "kept aside" to "keepaside", "put away" to "keepaside",
        "set apart" to "keepaside", "rainy day" to "keepaside", "emergency fund" to "keepaside", "safety net" to "keepaside", "emergency savings" to "keepaside",
        "left over" to "left", "left with" to "left",
        "debt free" to "debtfree", "free of debt" to "debtfree", "become free" to "debtfree", "debtfree" to "debtfree",
        "one time" to "lump", "lump sum" to "lump", "pay off" to "payoff", "paid off" to "payoff", "pay back" to "repay",
        "what if" to "whatif", "what happens if" to "whatif", "what would happen if" to "whatif", "what will happen if" to "whatif",
        "what can happen if" to "whatif", "in case i" to "whatif", "if i" to "whatif", "suppose" to "whatif",
        "how many" to "howmany", "number of" to "howmany", "how much" to "howmuch", "how long" to "howlong", "how soon" to "howlong", "how fast" to "howlong",
        "more than usual" to "unusual", "more than normal" to "unusual", "higher than usual" to "unusual", "higher than normal" to "unusual",
        "above average" to "unusual", "above normal" to "unusual", "than usual" to "unusual", "than normal" to "unusual", "out of the ordinary" to "unusual",
        "per day" to "daily", "a day" to "daily", "each day" to "daily", "every day" to "daily",
        "per month" to "monthly", "a month" to "monthly", "each month" to "monthly", "every month" to "monthly",
        "per year" to "annual", "a year" to "annual", "each year" to "annual", "every year" to "annual", "per annum" to "annual",
        "next month" to "nextmonth",
        "end of the month" to "monthend", "end of this month" to "monthend", "end of month" to "monthend", "month end" to "monthend", "by month end" to "monthend",
        "too much" to "toomuch", "more than i should" to "toomuch",
        "financial health" to "healthq", "money health" to "healthq", "health score" to "healthq", "financial condition" to "healthq",
        "financial position" to "healthq", "financial situation" to "healthq", "financial shape" to "healthq", "how am i doing" to "healthq",
        "in good shape" to "healthq", "financially healthy" to "healthq", "financially fit" to "healthq",
        "most expensive" to "big spend", "costs the most" to "big spend", "cost the most" to "big spend", "spend the most" to "big spend", "spent the most" to "big spend",
        "the most" to "big", "the highest" to "big", "the largest" to "big", "the biggest" to "big",
        "another emi" to "newemi", "new emi" to "newemi", "another loan" to "newemi", "new loan" to "newemi", "take another" to "newemi", "take a loan" to "newemi",
        "what can you do" to "help", "what can i ask" to "help",
        "good morning" to "greet", "good afternoon" to "greet", "good evening" to "greet",
        "rate my finances" to "healthq", "rate my finance" to "healthq", "rate my money" to "healthq",
        "savings rate" to "savingsrate", "saving rate" to "savingsrate", "too high" to "toomuch",
        "going to" to "forecast", "on track" to "forecast within", "if my" to "whatif", "can you do" to "help",
        "am i" to "personal", "do i" to "personal", "did i" to "personal did", "have i" to "personal did",
    ).sortedByDescending { it.first.length }.map { Regex("\\b" + Regex.escape(it.first) + "\\b") to it.second }

    private val CONTRACTION_LIST = listOf(
        "what's" to "what is", "whats" to "what is", "how's" to "how is", "that's" to "that is", "it's" to "it is", "i'm" to "i am", "im" to "i am",
        "i've" to "i have", "i'll" to "i will", "i'd" to "i would", "don't" to "do not", "doesn't" to "does not", "didn't" to "did not",
        "can't" to "can not", "won't" to "will not", "isn't" to "is not", "aren't" to "are not", "wasn't" to "was not", "shouldn't" to "should not",
        "u" to "you", "ur" to "your", "wat" to "what", "wen" to "when", "pls" to "", "plz" to "", "please" to "",
    )
    private val CONTRACTIONS: List<Pair<Regex, String>> = CONTRACTION_LIST.map { Regex("\\b" + Regex.escape(it.first) + "\\b") to it.second }

    private val PROTECT = setOf(
        "about", "there", "other", "which", "where", "these", "those", "would", "could", "should", "every", "money", "today", "going", "after",
        "before", "doing", "being", "think", "thing", "things", "never", "always", "again", "still", "since", "until", "while", "though", "right",
        "great", "small", "large", "years", "weeks", "ahead", "above", "below", "under", "through", "during", "between", "another", "mostly",
        "maybe", "month", "weekly", "tomorrow", "yesterday", "number", "amount", "amounts", "much", "many", "first", "second",
        "third", "using", "monthly", "income", "salary", "enough", "spent", "spend", "world", "price", "prices", "weather", "capital",
        "france", "poem", "write", "story", "movie", "movies", "music", "joke", "tell", "name", "people", "president", "country",
    )

    fun singular(w: String): String = when {
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("sses") || w.endsWith("xes")) -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") -> w.dropLast(1)
        else -> w
    }

    /** Optimal-string-alignment distance (insert, delete, substitute, swap neighbours). */
    fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
            d[i][j] = v
        }
        return d[a.length][b.length]
    }

    private val VOCAB: List<String> = WORDS.keys.filter { it.length >= 5 }

    /** Repairs a likely typo by snapping it to exactly one known word (or custom name) that is very close. */
    fun fix(tok: String, extra: Set<String>): String {
        if (tok.length < 5 || tok in WORDS || tok in PROTECT || tok in extra || tok.any { it.isDigit() }) return tok
        val limit = if (tok.length >= 8) 2 else 1
        var best: String? = null
        var bestD = 99
        var tie = false
        for (v in VOCAB + extra.filter { it.length >= 4 }) {
            if (kotlin.math.abs(v.length - tok.length) > limit) continue
            val dd = distance(tok, v)
            if (dd > limit) continue
            if (dd < bestD) { best = v; bestD = dd; tie = false }
            else if (dd == bestD && best != v && (WORDS[best!!] ?: best) != (WORDS[v] ?: v)) tie = true
        }
        return if (best != null && !tie) best else tok
    }

    fun clean(raw: String): String {
        var s = " " + raw.lowercase().replace('\u2019', '\'') + " "
        for ((re, b) in CONTRACTIONS) s = re.replace(s, b)
        s = s.replace(Regex("[^a-z0-9% ]"), " ").replace(Regex("\\s+"), " ")
        return s.trim()
    }

    fun applyPhrases(s: String): String {
        var t = s
        for ((re, to) in PHRASES) t = re.replace(t, " $to ")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    fun mapToken(t: String): List<String> = (WORDS[t] ?: t).split(' ')
    fun isPluralTxn(t: String) = t in PLURAL_TXN
}

// ---------------------------------------------------------------- extraction

object Nlu {
    private val NUM = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12)
    private const val NUMPAT = "\\d{1,3}|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"
    private fun num(s: String) = s.toIntOrNull() ?: NUM[s]
    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    private val MONTH_ALT = (MONTHS + listOf("jan", "feb", "mar", "apr", "jun", "jul", "aug", "sept", "sep", "oct", "nov", "dec")).joinToString("|")
    private val MONTH_RE = Regex("\\b(?:(in|of|for|during|from|on)\\s+)?($MONTH_ALT)\\b(?:\\s+(\\d{4}))?")
    private val LAST_N = Regex("\\b(?:last|past|previous)\\s+($NUMPAT)\\s+(days?|weeks?|months?)\\b")
    private val HORIZON = Regex("\\b(?:in|over|after|within|for|next)\\s+(?:the\\s+next\\s+)?($NUMPAT)\\s*(years?|yrs?|months?|mos?)\\b")
    private val A_YEAR = Regex("\\b(?:(?:in|within|over) (?:a|one) year|by next year|next year)\\b")
    private val TOPIC = Regex("\\b(?:on|for|towards|into)\\s+(?:(?:my|the|a|an|this|that|each|every|any|all)\\s+)*([a-z]+)")
    private val STOP = setOf("it", "me", "them", "that", "this", "month", "week", "year", "day", "days", "time", "now", "myself", "us", "you", "everything", "anything", "something", "a", "an", "the", "my", "today")

    private fun monthIndex(name: String): Int = MONTHS.indexOfFirst { it == name || (name.length >= 3 && it.startsWith(name.take(3))) } + 1

    /** Finds a time period in the text and returns it together with the text minus that phrase. */
    fun extractPeriod(s: String, today: LocalDate): Pair<Period?, String> {
        fun cut(m: MatchResult) = (s.substring(0, m.range.first) + " " + s.substring(m.range.last + 1)).replace(Regex("\\s+"), " ").trim()
        LAST_N.find(s)?.let { m ->
            val n = num(m.groupValues[1]) ?: return@let
            val unit = m.groupValues[2]
            val p = when {
                unit.startsWith("day") -> Periods.lastDays(n, today)
                unit.startsWith("week") -> Periods.lastDays(n * 7, today, "the last $n week" + if (n == 1) "" else "s")
                else -> Period(today.minusMonths(n.toLong()).plusDays(1).toEpochDay(), today.toEpochDay(), "the last $n month" + if (n == 1) "" else "s", PeriodKind.DAYS)
            }
            return p to cut(m)
        }
        val simple = listOf<Pair<Regex, () -> Period>>(
            Regex("\\b(?:this|current) week\\b|\\bweek so far\\b") to { Periods.weekOf(today, today) },
            Regex("\\b(?:last|previous|prior) week\\b") to { Periods.weekOf(today.minusWeeks(1), today) },
            Regex("\\bpast week\\b") to { Periods.lastDays(7, today) },
            Regex("\\b(?:this|current) month\\b|\\bmonth so far\\b|\\bso far this month\\b") to { Periods.month(YearMonth.from(today), today) },
            Regex("\\b(?:last|previous|prior) month\\b") to { Periods.month(YearMonth.from(today).minusMonths(1), today) },
            Regex("\\bpast month\\b") to { Periods.lastDays(30, today) },
            Regex("\\btoday\\b") to { Periods.day(today, today) },
            Regex("\\b(?:yesterday|yday)\\b") to { Periods.day(today.minusDays(1), today) },
            Regex("\\b(?:this|current) year\\b|\\bytd\\b|\\byear to date\\b") to { Periods.year(today.year, today) },
            Regex("\\b(?:last|previous) year\\b") to { Periods.year(today.year - 1, today) },
            Regex("\\ball time\\b|\\bever\\b|\\bsince i started\\b|\\btill date\\b|\\bto date\\b|\\blifetime\\b|\\btill now\\b") to { Periods.all(today) },
        )
        for ((re, build) in simple) re.find(s)?.let { return build() to cut(it) }
        for (m in MONTH_RE.findAll(s)) {
            val prep = m.groupValues[1]
            val name = m.groupValues[2]
            val year = m.groupValues[3]
            val short = name.length <= 4 && name !in MONTHS || name == "may"
            if (short && prep.isEmpty() && year.isEmpty()) continue
            val idx = monthIndex(name)
            if (idx == 0) continue
            val cur = YearMonth.from(today)
            var ym = YearMonth.of(year.toIntOrNull() ?: today.year, idx)
            if (year.isEmpty() && ym.isAfter(cur)) ym = ym.minusYears(1)
            return Periods.month(ym, today) to cut(m)
        }
        return null to s
    }

    fun extractHorizon(s: String): Pair<Int?, String> {
        if ("sav" in s) A_YEAR.find(s)?.let { y -> return 12 to (s.substring(0, y.range.first) + " " + s.substring(y.range.last + 1)).replace(Regex("\\s+"), " ").trim() }
        val m = HORIZON.find(s) ?: return null to s
        val n = num(m.groupValues[1]) ?: return null to s
        val months = if (m.groupValues[2].startsWith("y")) n * 12 else n
        return months to (s.substring(0, m.range.first) + " " + s.substring(m.range.last + 1)).replace(Regex("\\s+"), " ").trim()
    }

    private val ALIASES: Map<String, String> = mapOf(
        "food" to "eating dining restaurant lunch dinner breakfast snack takeout takeaway swiggy zomato meal cafe coffee tea eat",
        "groceries" to "grocery vegetable supermarket kirana grocer fruit",
        "transport" to "commute petrol fuel diesel cab taxi uber ola metro bus auto ride parking toll transportation commuting",
        "shopping" to "clothes clothing shop amazon flipkart fashion shoe",
        "entertainment" to "movie film game gaming concert fun cinema",
        "bills" to "bill electricity utility recharge internet wifi",
        "health" to "medical medicine doctor hospital pharmacy medication clinic dental",
        "education" to "school tuition course fee college",
        "personal care" to "salon grooming spa beauty haircut",
        "travel" to "trip vacation holiday flight hotel tour",
    )
    private val ALIAS_TO_CAT: Map<String, String> = ALIASES.flatMap { (cat, ws) -> ws.split(' ').map { it to cat } }.toMap()

    private fun nameTokens(name: String) = Lex.clean(name).split(' ').filter { it.isNotEmpty() }.map { Lex.singular(it) }

    fun resolveCategory(qTokens: Set<String>, cats: List<CategoryEntity>): CategoryEntity? {
        var best: CategoryEntity? = null
        var bestN = 0
        for (c in cats) {
            val n = c.name.lowercase().trim()
            if (n == "other" || (c.kind == TxType.INCOME && n == "income")) continue
            val t = nameTokens(c.name)
            if (t.isEmpty() || !qTokens.containsAll(t)) continue
            val score = t.size * 2 + if (c.kind == TxType.EXPENSE) 1 else 0
            if (score > bestN) { best = c; bestN = score }
        }
        if (best != null) return best
        for (t in qTokens) {
            val target = ALIAS_TO_CAT[t] ?: continue
            cats.firstOrNull { it.name.equals(target, ignoreCase = true) && it.kind == TxType.EXPENSE }?.let { return it }
        }
        return null
    }

    fun parse(raw: String, input: IntelInput): Parsed {
        val today = input.today
        val lower = raw.lowercase()
        val amounts = Assistant.parseAmounts(lower)
        val rate = Assistant.parseRate(lower)
        var s = Lex.clean(raw)
        val (period, s1) = extractPeriod(s, today)
        val (horizon, s2) = extractHorizon(s1)
        s = Lex.applyPhrases(s2)

        val activeLoans = input.loans.filter { it.status == LoanStatus.ACTIVE }
        val custom = HashSet<String>()
        input.cats.forEach { custom.addAll(nameTokens(it.name)) }
        activeLoans.forEach { custom.addAll(nameTokens(it.name)) }
        input.subs.forEach { custom.addAll(nameTokens(it.name)) }

        val rawTokens = s.split(' ').filter { it.isNotEmpty() }
        val fixed = rawTokens.map { Lex.fix(it, custom + ALIAS_TO_CAT.keys) }
        val qTokens = fixed.map { Lex.singular(it) }.toSet()
        // Category names are matched before phrase rewriting, which turns "i" or "did i" into "personal" and would
        // otherwise make "did I spend on pet care" look like Personal Care.
        val nameWords = s2.split(' ').filter { it.isNotEmpty() }.map { Lex.singular(Lex.fix(it, custom + ALIAS_TO_CAT.keys)) }.toSet()
        val category = resolveCategory(nameWords, input.cats)

        val concepts = LinkedHashSet<String>()
        var pronoun = false
        for (t in fixed) {
            if (t.isEmpty() || t.all { it.isDigit() } || Regex("\\d+(k|l|cr|lakhs?|crores?)?").matches(t) || t in setOf("rs", "inr", "percent", "lakh", "lakhs", "crore", "crores", "thousand")) continue
            if (t == "it" || t == "that" || t == "this" || t == "those" || t == "them" || t == "these") pronoun = true
            concepts.addAll(Lex.mapToken(t))
            if (Lex.isPluralTxn(t)) concepts.add("txnpl")
        }
        if (category != null) concepts.add("catpresent")
        if (period != null) concepts.add("periodpresent")
        if (amounts.isNotEmpty()) concepts.add("amountpresent")
        if (amounts.size >= 2) concepts.add("amount2")
        if (rate != null) concepts.add("ratepresent")
        if (horizon != null) { concepts.add("horizon"); concepts.add("tenure") }

        val loan = activeLoans.firstOrNull { l ->
            val t = nameTokens(l.name).filter { it != "loan" && it != "emi" }
            t.isNotEmpty() && qTokens.containsAll(t)
        }
        val sub = input.subs.firstOrNull { sb ->
            val t = nameTokens(sb.name)
            t.isNotEmpty() && qTokens.containsAll(t)
        }
        if (sub != null) concepts.add("subs")

        var topic: String? = null
        if (category == null && loan == null && sub == null) {
            TOPIC.find(s)?.let { m ->
                val w = Lex.singular(Lex.fix(m.groupValues[1], custom))
                val known = w in Lex.WORDS || m.groupValues[1] in Lex.WORDS || w in STOP || w.length < 3
                if (!known) topic = m.groupValues[1]
            }
        }
        return Parsed(raw, s, concepts, period, amounts, rate, horizon, category, topic, loan, sub, pronoun, rawTokens.size)
    }
}

// ---------------------------------------------------------------- rules

private class Rule(val intent: AssistantIntent, val w: Double, val all: List<Set<String>>, val none: Set<String>) {
    fun score(c: Set<String>): Double? {
        if (none.isNotEmpty() && none.any { it in c }) return null
        for (g in all) if (g.none { it in c }) return null
        return w + 0.01 * all.size
    }
}

object Intents {
    private fun r(i: AssistantIntent, w: Double, vararg all: String, none: String = ""): Rule =
        Rule(i, w, all.map { it.split('|').toSet() }, if (none.isEmpty()) emptySet() else none.split('|').toSet())

    private val RULES: List<Rule> = listOf(
        r(AssistantIntent.INCOME_TOTAL, 5.0, "income"),
        r(AssistantIntent.INCOME_TOTAL, 6.6, "income", "howmuch|total|show|what|monthly"),
        r(AssistantIntent.INCOME_COMPARE, 9.0, "income", "compare"),
        r(AssistantIntent.INCOME_COMPARE, 8.6, "income", "more|less", none = "whatif|loan|emi"),
        r(AssistantIntent.WHATIF_INCOME, 9.4, "whatif", "income"),
        r(AssistantIntent.WHATIF_INCOME, 9.2, "income", "more", none = "compare|howmuch|unusual"),

        r(AssistantIntent.EXPENSE_TOTAL, 5.2, "spend"),
        r(AssistantIntent.EXPENSE_TOTAL, 6.6, "spend", "howmuch|total|show|what|many"),
        r(AssistantIntent.EXPENSE_WHERE, 9.0, "where", "go|spend"),
        r(AssistantIntent.EXPENSE_UNUSUAL, 9.0, "unusual", "spend"),
        r(AssistantIntent.EXPENSE_UNUSUAL, 8.0, "unusual"),
        r(AssistantIntent.EXPENSE_AVG, 9.0, "avg", "spend"),
        r(AssistantIntent.EXPENSE_HIGHEST_MONTH, 10.0, "big", "spend", "monthw"),
        r(AssistantIntent.TX_BIGGEST, 9.0, "big", "spend|txn", none = "monthw|category|subs|loan|emi|more"),
        r(AssistantIntent.CATEGORY_INCREASE, 10.0, "more", "big", "spend|category", none = "monthw|emi|loan|income|catpresent"),
        r(AssistantIntent.CATEGORY_TOP, 10.0, "where", "big", "spend", none = "monthw"),
        r(AssistantIntent.EXPENSE_WHERE, 9.5, "category", "spend|show", none = "big|more|less|reduce|budget|compare|catpresent"),
        r(AssistantIntent.EXPENSE_WHERE, 9.6, "breakdownw"),
        r(AssistantIntent.CATEGORY_REDUCE, 9.4, "spend", "less", "should|can", none = "whatif|compare|loan|emi"),
        r(AssistantIntent.WHATIF_REDUCE, 11.0, "whatif", "spend", "less", none = "income|emi|loan|unusual"),
        r(AssistantIntent.INCOME_AND_EXPENSE, 11.0, "income", "spend", none = "emi|loan|whatif|left|save|amount2|unusual|forecast|catpresent|subs|budget"),

        r(AssistantIntent.CATEGORY_SPEND, 9.0, "catpresent", "spend|cost|pay|howmuch|txn|show"),
        r(AssistantIntent.CATEGORY_TOP, 10.0, "big", "category"),
        r(AssistantIntent.CATEGORY_COMPARE, 10.0, "catpresent", "compare"),
        r(AssistantIntent.CATEGORY_COMPARE, 9.6, "catpresent", "more|less", "compare|monthw"),
        r(AssistantIntent.CATEGORY_INCREASE, 10.0, "category", "more", "big"),
        r(AssistantIntent.CATEGORY_INCREASE, 9.4, "category", "more", none = "catpresent"),
        r(AssistantIntent.CATEGORY_REDUCE, 10.0, "reduce", "category", none = "whatif"),
        r(AssistantIntent.CATEGORY_REDUCE, 9.3, "reduce", "which|where|what", "spend", none = "whatif"),
        r(AssistantIntent.CATEGORY_REDUCE, 8.6, "reduce", "can|should|what|which|where", none = "whatif|loan|emi|extra|pay"),
        r(AssistantIntent.WHATIF_REDUCE, 11.0, "whatif", "reduce"),

        r(AssistantIntent.CAN_SAVE, 7.5, "save", none = "did|savedpast|keepaside|enough|horizon|extra|lump|should|payoff|loan|emi|pay|repay"),
        r(AssistantIntent.CAN_SAVE, 9.0, "save", "howmuch|can", none = "did|savedpast|keepaside|enough|horizon|extra|lump|should|payoff|loan|emi|pay|repay"),
        r(AssistantIntent.SAVINGS_RECORDED, 10.0, "save", "did|savedpast"),
        r(AssistantIntent.SAVINGS_RECORDED, 10.0, "savedpast", none = "should"),
        r(AssistantIntent.SAVINGS_RECORDED, 8.0, "save", "periodpresent", none = "can|howmuch|forecast|enough|keepaside|horizon"),
        r(AssistantIntent.SAVINGS_ENOUGH, 10.0, "savingsrate"),
        r(AssistantIntent.SAVINGS_ENOUGH, 10.0, "save", "enough"),
        r(AssistantIntent.KEEP_ASIDE, 10.0, "keepaside"),
        r(AssistantIntent.KEEP_ASIDE, 10.0, "save", "should", none = "extra|loan|emi|pay"),
        r(AssistantIntent.SAVE_FUTURE, 11.0, "save", "horizon", none = "extra|loan|emi|pay"),
        r(AssistantIntent.FORECAST_LEFT, 10.6, "monthend", "save|left", none = "did|savedpast"),
        r(AssistantIntent.MONEY_LEFT, 7.2, "left", none = "loan|howmany"),
        r(AssistantIntent.MONEY_LEFT, 11.0, "left", "afterw"),
        r(AssistantIntent.MONEY_BALANCE, 9.0, "balance", none = "loan|outstanding|emi"),

        r(AssistantIntent.BUDGET_STATUS, 7.0, "budget"),
        r(AssistantIntent.BUDGET_STATUS, 9.6, "budget", "over|within"),
        r(AssistantIntent.BUDGET_STATUS, 8.4, "over", "spend", none = "toomuch"),
        r(AssistantIntent.BUDGET_REMAINING, 10.0, "budget", "left"),
        r(AssistantIntent.BUDGET_CATEGORY_EXCEEDED, 11.0, "budget", "over", "category|which"),
        r(AssistantIntent.BUDGET_CATEGORY_EXCEEDED, 10.0, "budget", "category", none = "left|daily|forecast"),
        r(AssistantIntent.DAILY_LIMIT, 10.0, "daily", "spend|limit|howmuch|can|budget", none = "avg"),
        r(AssistantIntent.DAILY_LIMIT, 9.8, "limit", "spend|howmuch|daily"),

        r(AssistantIntent.TX_LAST, 10.0, "recent", "spend|txn", none = "txnpl|compare|more|less|monthw"),
        r(AssistantIntent.TX_RECENT, 10.2, "recent|show", "spend|txn", "txnpl", none = "total|howmuch|howmany|catpresent|periodpresent"),
        r(AssistantIntent.TX_LIST_PERIOD, 9.0, "what", "spend", "did", "periodpresent", none = "howmuch|total|howmany|catpresent"),
        r(AssistantIntent.TX_LIST_PERIOD, 8.8, "show", "spend|txn", "periodpresent", none = "howmuch|total|howmany|catpresent"),
        r(AssistantIntent.TX_COUNT, 11.0, "howmany", "txn|spend", none = "loan|emi|subs"),

        r(AssistantIntent.SUBS_LIST, 6.0, "subs"),
        r(AssistantIntent.SUBS_COST, 8.6, "subs", "cost|howmuch|total|pay|spend"),
        r(AssistantIntent.SUBS_LIST, 8.0, "subs", "show|what|which|have|list"),
        r(AssistantIntent.SUBS_TOP, 10.0, "subs", "big"),
        r(AssistantIntent.SUBS_NEXT, 10.0, "subs", "nextmonth"),
        r(AssistantIntent.SUBS_NEXT, 9.0, "nextmonth", "pay|howmuch|due"),
        r(AssistantIntent.SUBS_ANNUAL, 10.0, "subs", "annual"),

        r(AssistantIntent.LOAN_OUTSTANDING, 6.5, "loan"),
        r(AssistantIntent.LOAN_OUTSTANDING, 8.6, "loan", "howmuch|outstanding|total|show"),
        r(AssistantIntent.LOAN_OUTSTANDING, 9.0, "outstanding"),
        r(AssistantIntent.LOAN_OUTSTANDING, 10.0, "left", "loan"),
        r(AssistantIntent.LOAN_COUNT, 11.0, "howmany", "loan|emi", none = "left|txn|subs"),
        r(AssistantIntent.LOAN_REMAINING, 11.5, "left", "emi|loan|repay|pay", "howmany"),
        r(AssistantIntent.LOAN_REMAINING, 11.4, "left", "emi", none = "income|afterw|spend|budget|howmuch|monthly"),
        r(AssistantIntent.LOAN_EMI_MONTHLY, 6.5, "emi", none = "income"),
        r(AssistantIntent.LOAN_EMI_MONTHLY, 9.0, "emi", "howmuch|monthly|total|pay", none = "income|left|howmany|whatif|afford|newemi|more"),
        r(AssistantIntent.LOAN_EMI_MONTHLY, 8.7, "emi", "what|show", none = "income|left|howmany|whatif|afford|newemi|more|when|extra|interest|finish|which|ratepresent"),
        r(AssistantIntent.LOAN_FINISH, 9.4, "when", "emi"),
        r(AssistantIntent.LOAN_FINISH, 10.0, "when", "loan|emi", "payoff"),
        r(AssistantIntent.LOAN_FINISH, 10.0, "loan|emi", "finish", none = "howmany|which|extra|lump|amountpresent|faster|howmuch|whatif|priority"),
        r(AssistantIntent.LOAN_FINISH, 9.4, "when", "loan", "finish"),
        r(AssistantIntent.LOAN_FINISH, 10.0, "when", "emi|loan", "finish"),
        r(AssistantIntent.DEBT_FREE, 9.0, "debtfree"),
        r(AssistantIntent.DEBT_FREE, 9.0, "howlong", "loan|emi|debtfree"),
        r(AssistantIntent.LOAN_PRIORITY, 11.0, "which", "loan|emi", "priority|repay|pay|finish|should"),
        r(AssistantIntent.LOAN_PRIORITY, 10.5, "priority", "loan|emi"),
        r(AssistantIntent.LOAN_PRIORITY, 11.0, "strategy"),
        r(AssistantIntent.LOAN_INTEREST, 9.0, "interest", none = "income"),
        r(AssistantIntent.LOAN_INTEREST, 9.4, "interest", "howmuch|total|pay|loan|emi"),
        r(AssistantIntent.LOAN_EXTRA, 11.0, "extra", "amountpresent|whatif|pay|repay|howmuch|can|loan|emi"),
        r(AssistantIntent.LOAN_EXTRA, 10.4, "whatif|can|save|howmuch", "pay|repay", "amountpresent", "more"),
        r(AssistantIntent.LOAN_EXTRA, 10.45, "pay|repay", "amountpresent", "more", "loan|emi|monthly", none = "income"),
        r(AssistantIntent.LOAN_LUMP, 11.5, "prepay", "amountpresent", none = "monthly"),
        r(AssistantIntent.LOAN_LUMP, 11.0, "lump|payoff", "amountpresent"),
        r(AssistantIntent.LOAN_LUMP, 9.5, "lump"),
        r(AssistantIntent.LOAN_LUMP, 9.5, "payoff", "loan|emi", none = "howlong|when"),
        r(AssistantIntent.LOAN_CHANGE_EMI, 11.0, "whatif", "emi", "amountpresent", none = "extra"),
        r(AssistantIntent.LOAN_CHANGE_EMI, 10.2, "more", "emi", "amountpresent"),
        r(AssistantIntent.LOAN_CHANGE_EMI, 10.0, "more", "emi", none = "afford|newemi|income"),
        r(AssistantIntent.LOAN_FASTER, 11.0, "faster"),
        r(AssistantIntent.AFFORD_NEW, 11.2, "afford", "emi|loan|newemi"),
        r(AssistantIntent.AFFORD_NEW, 10.8, "newemi", "afford|can"),
        r(AssistantIntent.LOAN_QUOTE, 11.5, "loan|emi", "ratepresent", "tenure", none = "income"),
        r(AssistantIntent.HYPOTHETICAL, 13.0, "income", "loan", "amount2", "howlong|debtfree"),
        r(AssistantIntent.COMMITTED, 10.0, "committed"),
        r(AssistantIntent.EMI_SHARE, 10.5, "income", "emi|loan", none = "amount2|howlong|debtfree"),

        r(AssistantIntent.HEALTH_SCORE, 9.5, "healthq"),
        r(AssistantIntent.HEALTH_SCORE, 8.4, "finance", "how|doing|healthq"),
        r(AssistantIntent.HEALTH_TOO_MUCH, 10.0, "toomuch", "spend"),
        r(AssistantIntent.HEALTH_TOO_MUCH, 9.0, "toomuch"),
        r(AssistantIntent.HEALTH_IMPROVE, 10.0, "improve"),
        r(AssistantIntent.HEALTH_PROBLEM, 10.5, "problem"),
        r(AssistantIntent.HEALTH_SUMMARY, 10.0, "summary"),
        r(AssistantIntent.HEALTH_SUMMARY, 9.0, "finance", "show|can"),

        r(AssistantIntent.FORECAST_SPEND, 9.5, "forecast", "spend"),
        r(AssistantIntent.FORECAST_SPEND, 9.0, "monthend", "spend"),
        r(AssistantIntent.FORECAST_LEFT, 10.5, "forecast", "left"),
        r(AssistantIntent.FORECAST_BUDGET, 11.0, "forecast", "budget", "over|within"),
        r(AssistantIntent.FORECAST_BUDGET, 10.6, "forecast", "over", "spend"),
        r(AssistantIntent.COMPARE_MONTHS, 8.0, "compare", none = "income|catpresent|category|loan|emi|subs"),
        r(AssistantIntent.COMPARE_MONTHS, 9.2, "compare", "spend", none = "catpresent|category"),

        r(AssistantIntent.HELP, 10.0, "help"),
        r(AssistantIntent.HELP, 10.0, "what", "can", "you"),
        r(AssistantIntent.GREETING, 10.0, "greet"),
    )

    private val THIRD_PARTY = Regex("\\b(banks?|companies|company|government|governments|country|countries|people|everyone|someone|somebody|india|usa|world|stocks?|bitcoin|crypto|gold|the market|rbi|lenders?)\\b")

    const val ACCEPT = 5.0
    const val CLARIFY = 3.0

    fun classify(raw: String, input: IntelInput): Understanding = classify(Nlu.parse(raw, input))

    fun classify(p: Parsed): Understanding {
        val best = HashMap<AssistantIntent, Double>()
        for (rule in RULES) {
            val s = rule.score(p.concepts) ?: continue
            if (s > (best[rule.intent] ?: 0.0)) best[rule.intent] = s
        }
        val ranked = best.entries.sortedByDescending { it.value }.map { it.key to it.value }
        val top = ranked.firstOrNull() ?: return Understanding(AssistantIntent.UNKNOWN, 0.0, p, emptyList())
        // A question about somebody else's subject ("how much interest does a bank pay") is general knowledge, not about this user's data.
        val personal = "personal" in p.concepts || "you" in p.concepts
        if (THIRD_PARTY.containsMatchIn(p.clean) && !personal && top.second < 12.0 && top.first != AssistantIntent.HELP && top.first != AssistantIntent.GREETING) {
            return Understanding(AssistantIntent.UNKNOWN, top.second, p, ranked)
        }
        return Understanding(top.first, top.second, p, ranked)
    }
}
