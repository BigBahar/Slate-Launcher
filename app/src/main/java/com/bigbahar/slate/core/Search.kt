package com.bigbahar.slate.core

import java.math.BigDecimal
import java.math.MathContext
import java.text.Normalizer

object Search {
    fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

    /** Lower is better; null when it does not match. Whole name, start, word start, initials, anywhere. */
    fun rank(query: String, label: String): Int? {
        val q = plain(query); val l = plain(label)
        if (q.isEmpty()) return null
        val words = l.split(' ', '-', '_', '.').filter { it.isNotEmpty() }
        return when {
            l == q -> 0
            l.startsWith(q) -> 1
            words.any { it.startsWith(q) } -> 2
            q.length > 1 && words.joinToString("") { it.take(1) }.startsWith(q) -> 3
            q in l -> 4
            else -> null
        }
    }

    fun apps(query: String, apps: List<AppMeta>, opens: Map<String, Int>): List<AppMeta> = apps.mapNotNull { a -> rank(query, a.label)?.let { it to a } }
        .sortedWith(compareBy({ it.first }, { -(opens[it.second.key] ?: 0) }, { it.second.label.lowercase() })).map { it.second }

    /** The answer when the query is a sum such as `12*(3+4)` or `15% * 80`; otherwise null. */
    fun sum(query: String): String? {
        val s = query.replace("×", "*").replace("÷", "/").replace(",", "").filterNot { it.isWhitespace() }.removeSuffix("=")
        if (s.length > 100 || s.none { it.isDigit() } || s.drop(1).none { it in "+-*/%^" }) return null
        return try {
            val p = Parser(s); val v = p.sum()
            if (p.at != s.length) null else v.round(MathContext(12)).stripTrailingZeros().toPlainString()
        } catch (_: ArithmeticException) { null } catch (_: NumberFormatException) { null } catch (_: IllegalStateException) { null }
    }

    private class Parser(val s: String) {
        var at = 0
        private fun eat(c: Char) = (at < s.length && s[at] == c).also { if (it) at++ }
        fun sum(): BigDecimal { var v = product(); while (true) v = if (eat('+')) v + product() else if (eat('-')) v - product() else return v }
        private fun product(): BigDecimal {
            var v = sign()
            while (true) v = if (eat('*')) v * sign() else if (eat('/')) v.divide(sign(), MathContext.DECIMAL64) else return v
        }
        private fun sign(): BigDecimal = if (eat('-')) -sign() else power()
        private fun power(): BigDecimal {
            val b = atom()
            if (!eat('^')) return b
            val e = sign().intValueExact(); check(e in -99..99)
            return b.pow(e, MathContext.DECIMAL64)
        }
        private fun atom(): BigDecimal {
            var v = if (eat('(')) sum().also { check(eat(')')) } else {
                val from = at; while (at < s.length && (s[at].isDigit() || s[at] == '.')) at++
                BigDecimal(s.substring(from, at))
            }
            while (eat('%')) v = v.divide(BigDecimal(100))
            return v
        }
    }
}
