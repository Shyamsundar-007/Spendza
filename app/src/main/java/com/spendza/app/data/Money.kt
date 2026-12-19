package com.spendza.app.data

import java.math.BigDecimal
import kotlin.math.abs

data class CurrencyInfo(val code: String, val symbol: String, val name: String, val indian: Boolean = false)

/** Spendza supports Indian Rupees only. There is no currency selection or conversion. */
object Currencies {
    val INR = CurrencyInfo("INR", "\u20B9", "Indian Rupee", indian = true)
    val all = listOf(INR)

    /** Always returns INR, including for stale preference values saved by older versions. */
    @Suppress("UNUSED_PARAMETER")
    fun byCode(code: String): CurrencyInfo = INR
}

object Money {
    /** 999,999,999.99 in minor units. */
    const val MAX_MINOR = 99_999_999_999L

    private val AMOUNT = Regex("""\d+(\.\d{0,2})?""")

    /** Parses user input such as "1,234.5" into minor units. Returns null when invalid. */
    fun parse(input: String): Long? {
        val s = input.trim().replace(",", "").removeSuffix(".")
        if (s.isEmpty() || s.length > 20 || !AMOUNT.matches(s)) return null
        // Compare as BigDecimal first: BigDecimal.toLong() silently wraps around on overflow.
        val minor = BigDecimal(s).movePointRight(2)
        return if (minor.signum() > 0 && minor <= BigDecimal(MAX_MINOR)) minor.toLong() else null
    }

    /** Plain machine-friendly decimal, e.g. 123456 -> "1234.56". */
    fun toPlain(minor: Long): String {
        val a = abs(minor)
        return (if (minor < 0) "-" else "") + "${a / 100}.${(a % 100).toString().padStart(2, '0')}"
    }

    private fun group(n: Long, indian: Boolean): String {
        val s = n.toString()
        if (s.length <= 3) return s
        val head = s.dropLast(3)
        val tail = s.takeLast(3)
        val size = if (indian) 2 else 3
        val parts = head.reversed().chunked(size).map { it.reversed() }.reversed()
        return parts.joinToString(",") + "," + tail
    }

    fun format(minor: Long, c: CurrencyInfo, decimals: Boolean = true): String {
        val a = abs(minor)
        val sign = if (minor < 0) "-" else ""
        val whole = group(a / 100, c.indian)
        return if (decimals) "$sign${c.symbol}$whole.${(a % 100).toString().padStart(2, '0')}" else "$sign${c.symbol}$whole"
    }

    /** Short form for chart axes: 12.5k, 3.2L, 1.1Cr. */
    fun compact(minor: Long, c: CurrencyInfo): String {
        val v = abs(minor) / 100.0
        fun t(x: Double) = (Math.round(x * 10) / 10.0).toString().removeSuffix(".0")
        val body = if (c.indian) when {
            v >= 1e7 -> t(v / 1e7) + "Cr"
            v >= 1e5 -> t(v / 1e5) + "L"
            v >= 1e3 -> t(v / 1e3) + "k"
            else -> t(v)
        } else when {
            v >= 1e6 -> t(v / 1e6) + "M"
            v >= 1e3 -> t(v / 1e3) + "k"
            else -> t(v)
        }
        return (if (minor < 0) "-" else "") + c.symbol + body
    }
}
