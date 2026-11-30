package com.infikey.ime

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.floor

/**
 * Pure-text helpers behind the smart chips: inline calculator (#41),
 * Indian lakh/crore grouping (#72), Indic numerals (#51), date chips (#54),
 * emoji-from-text (#79), auto-emoji (#80), case cycling (#50), clipboard
 * cleaning (#75), script detection (#45). No state, no permissions.
 */
object SmartText {

    // ---- inline calculator: "=12*(3+4)" → "84" ----
    fun calc(input: String): String? {
        val expr = input.trim().removePrefix("=").trim()
        if (expr.isEmpty() || !expr.matches(Regex("[0-9+\\-*/%(). xX×÷]+"))) return null
        if (!expr.any { it in "+-*/%xX×÷" }) return null
        // user spec: x/X/× multiply, % and ÷ divide ('%' used to be modulo —
        // shortcut: real modulo is gone from the chip; upgrade path: a
        // settings toggle if anyone ever asks for it back)
        val normalized = expr.replace('x', '*').replace('X', '*').replace('×', '*')
            .replace('%', '/').replace('÷', '/')
        return runCatching { eval(normalized).strip() }.getOrNull()
    }

    private fun eval(s: String): Double {
        // \.\d+ joins the token set so leading-dot decimals (".5+1") tokenize
        // whole — the old pattern skipped the lone dot and evaluated the
        // leftover digits ("5"+"+1" = 6)
        val tokens = Regex("\\d+\\.?\\d*|\\.\\d+|[+\\-*/%()]").findAll(s).map { it.value }.toList()
        // tokenize must cover the whole expression: a stray dot ("..5+1")
        // used to be silently dropped and the rest evaluated on its own
        if (tokens.joinToString("").length != s.replace(" ", "").length) {
            throw ArithmeticException("unmatched input")
        }
        val out = ArrayDeque<Double>()
        val ops = ArrayDeque<Char>()
        fun precedence(c: Char) = when (c) { '+', '-' -> 1; '*', '/', '%' -> 2; else -> 0 }
        fun apply() {
            val b = out.removeLast(); val a = out.removeLast()
            out.addLast(when (ops.removeLast()) {
                '+' -> a + b; '-' -> a - b; '*' -> a * b
                '/' -> if (b == 0.0) throw ArithmeticException("div0") else a / b
                else -> if (b == 0.0) throw ArithmeticException("mod0") else a % b
            })
        }
        var prev = ""
        for (t in tokens) {
            val num = t.toDoubleOrNull()
            when {
                num != null -> {
                    // two adjacent number literals ("5..2" tokenizes as "5."
                    // + ".2") never form a valid expression — reject instead
                    // of evaluating the leftover digits
                    if (prev.toDoubleOrNull() != null) throw ArithmeticException("adjacent numbers")
                    out.addLast(num)
                }
                t == "(" -> ops.addLast('(')
                t == ")" -> { while (ops.isNotEmpty() && ops.last() != '(') apply(); ops.removeLastOrNull() }
                else -> {
                    val unary = t == "-" && (prev.isEmpty() || prev in listOf("+", "-", "*", "/", "%", "("))
                    if (unary) {
                        // unary minus binds to its operand: running the
                        // precedence loop here collapsed "3*-2" into (3*0)-2
                        out.addLast(0.0)
                    } else {
                        while (ops.isNotEmpty() && ops.last() != '(' && precedence(ops.last()) >= precedence(t[0])) apply()
                    }
                    ops.addLast(t[0])
                }
            }
            prev = t
        }
        while (ops.isNotEmpty()) { if (ops.last() == '(') ops.removeLast() else apply() }
        return out.lastOrNull() ?: throw ArithmeticException("empty")
    }

    private fun Double.strip(): String =
        if (this == floor(this) && !isInfinite() && kotlin.math.abs(this) < 1e15) toLong().toString()
        // Locale.US: the default locale writes "12,5" in comma-decimal locales
        // and the chip then commits that comma-laden string into the field
        else String.format(java.util.Locale.US, "%.4f", this).trimEnd('0').trimEnd('.')

    /** 1234567 → "12,34,567" — Indian lakh/crore digit grouping. */
    fun lakh(digits: String): String {
        val neg = digits.startsWith("-")
        val d = digits.trimStart('-')
        if (d.length <= 3) return digits
        val last3 = d.takeLast(3)
        var rest = d.dropLast(3)
        val groups = mutableListOf<String>()
        while (rest.length > 2) { groups.add(rest.takeLast(2)); rest = rest.dropLast(2) }
        if (rest.isNotEmpty()) groups.add(rest)
        return (if (neg) "-" else "") + groups.reversed().joinToString(",") + "," + last3
    }

    private val INDIC_ZERO = mapOf(
        "devanagari" to 0x0966, "bengali" to 0x09E6, "tamil" to 0x0BE6,
        "telugu" to 0x0C66, "kannada" to 0x0CE6, "malayalam" to 0x0D66,
        "gujarati" to 0x0AE6, "gurmukhi" to 0x0A66, "odia" to 0x0B66,
        "urdu" to 0x06F0
    )

    /** 123 → १२३ for the active script layout; null when not applicable. */
    fun indicDigits(s: String, layoutId: String): String? {
        if (!s.any { it.isDigit() }) return null
        val zero = INDIC_ZERO[layoutId] ?: return null
        return s.map { if (it in '0'..'9') (zero + (it - '0')).toChar() else it }.joinToString("")
    }

    fun dateChips(): List<Pair<String, String>> {
        val cal = Calendar.getInstance()
        val day = SimpleDateFormat("dd/MM/yyyy", Locale.ENGLISH)
        val today = day.format(cal.time)
        cal.add(Calendar.DATE, 1)
        val tomorrow = day.format(cal.time)
        val weekday = SimpleDateFormat("EEEE", Locale.ENGLISH).format(Calendar.getInstance().time)
        return listOf("📅 $today" to today, "🌙 $tomorrow" to tomorrow, "📆 $weekday" to weekday)
    }

    private val WORD_EMOJI = mapOf(
        "happy" to "😊", "birthday" to "🎂", "love" to "❤️", "thanks" to "🙏", "thank" to "🙏",
        "congrats" to "🎉", "congratulations" to "🎉", "sorry" to "🙏", "good" to "👍", "great" to "👍",
        "nice" to "👌", "fire" to "🔥", "sad" to "😢", "cry" to "😭", "laugh" to "😂", "funny" to "😂",
        "food" to "🍛", "chai" to "☕", "coffee" to "☕", "tea" to "🍵", "sleep" to "😴", "tired" to "🥱",
        "work" to "💼", "meeting" to "📅", "exam" to "📚", "study" to "📚", "win" to "🏆", "diwali" to "🪔",
        "festival" to "🎊", "rain" to "🌧️", "morning" to "🌅", "night" to "🌙", "wow" to "😮",
        "angry" to "😠", "heart" to "❤️", "hug" to "🫂", "party" to "🎉", "gift" to "🎁",
        "phone" to "📱", "money" to "💰", "ok" to "👌", "done" to "✅"
    )

    fun emojiFor(text: String): String? {
        val words = text.lowercase().trim().split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        return words.lastOrNull { WORD_EMOJI.containsKey(it) }?.let { WORD_EMOJI[it] }
    }

    /** Auto-emoji: fitting emoji for a finished sentence. */
    fun autoEmoji(sentence: String): String? {
        if (sentence.length < 4) return null
        return emojiFor(sentence)?.let { " $it" }
    }

    /** Case cycle: lower → UPPER → Title → lower … */
    fun caseCycle(word: String): String {
        val letters = word.filter { it.isLetter() }
        if (letters.isEmpty()) return word
        return when {
            letters.all { it.isUpperCase() } -> word.lowercase().replaceFirstChar { it.uppercaseChar() }
            letters.all { it.isLowerCase() } -> word.uppercase()
            else -> word.lowercase()
        }
    }

    /** Strips zero-width and control characters (clipboard → clean text). */
    fun cleanText(s: String): String = s.filter {
        val c = it.code
        !(c == 0x200B || c == 0x200C || c == 0x200D || c == 0xFEFF ||
            (c < 0x20 && c != '\n'.code && c != '\t'.code))
    }

    /** Script of a text sample, as a layout id — used for auto-switch hints. */
    fun scriptOf(s: String): String? = when {
        s.any { it.code in 0x0900..0x097F } -> "devanagari"
        s.any { it.code in 0x0980..0x09FF } -> "bengali"
        s.any { it.code in 0x0A00..0x0A7F } -> "gurmukhi"
        s.any { it.code in 0x0A80..0x0AFF } -> "gujarati"
        s.any { it.code in 0x0B00..0x0B7F } -> "odia"
        s.any { it.code in 0x0B80..0x0BFF } -> "tamil"
        s.any { it.code in 0x0C00..0x0C7F } -> "telugu"
        s.any { it.code in 0x0C80..0x0CFF } -> "kannada"
        s.any { it.code in 0x0D00..0x0D7F } -> "malayalam"
        s.any { it.code in 0x0600..0x06FF } -> "urdu"
        s.any { it.code in 0x1C50..0x1C7F } -> "ol_chiki"
        else -> null
    }

    /**
     * Safe grapheme delete (#19): length in chars of the cluster right before
     * the cursor. Emoji ZWJ sequences, skin tones, variation selectors and
     * Indic matra/virama/nukta chains are never split in half.
     */
    fun clusterLen(before: String): Int {
        if (before.isEmpty()) return 0
        var end = before.length
        var count = 0
        // 1) trailing combining / enclosing marks, joiners and selectors
        while (end > 0) {
            val c = before[end - 1]
            val t = Character.getType(c)
            if (c.code == 0x200C || c.code == 0x200D || c.code == 0xFE0F || c.code == 0xFE0E ||
                t == Character.NON_SPACING_MARK.toInt() ||
                t == Character.COMBINING_SPACING_MARK.toInt() ||
                t == Character.ENCLOSING_MARK.toInt()   // U+20E3 keycap
            ) { end--; count++ } else break
        }
        // 2) one base code point (surrogate-pair aware)
        var baseCp = 0
        if (end > 0) {
            val c = before[end - 1]
            val paired = Character.isLowSurrogate(c) && end >= 2 &&
                Character.isHighSurrogate(before[end - 2])
            baseCp = if (paired) Character.toCodePoint(before[end - 2], c) else c.code
            count += if (paired) 2 else 1
            end -= if (paired) 2 else 1
            // 2b) a skin-tone modifier (U+1F3FB–1F3FF) pulls its emoji base
            //     along — deleting 👋🏽 used to split base and tone in half
            if (baseCp in 0x1F3FB..0x1F3FF && end >= 1) {
                if (end >= 2 && Character.isHighSurrogate(before[end - 2]) &&
                    Character.isLowSurrogate(before[end - 1])
                ) { count += 2; end -= 2 } else { count++; end-- }
            }
            // 2c) a flag's second regional indicator pulls the first half along
            if (baseCp in 0x1F1E6..0x1F1FF && end >= 2) {
                val hi = before[end - 2]
                val lo = before[end - 1]
                if (Character.isHighSurrogate(hi) && Character.isLowSurrogate(lo) &&
                    Character.toCodePoint(hi, lo) in 0x1F1E6..0x1F1FF
                ) { count += 2; end -= 2 }
            }
            // 2d) consonant+virama pairs stacked before the base (स्ते is one
            //     grapheme) — deleting used to leave a dangling halant
            while (end >= 2) {
                val c2 = before[end - 1]
                if (Character.getType(c2) == Character.NON_SPACING_MARK.toInt() &&
                    before[end - 2].isLetter()
                ) { count += 2; end -= 2 } else break
            }
        }
        // 3) ZWJ-joined sequence (👨‍👩‍👧): keep consuming the previous cluster
        if (end > 0 && before[end - 1].code == 0x200D) count += clusterLen(before.substring(0, end))
        return count.coerceAtLeast(1)
    }

    // ---- Indian greetings pack (#83): quick chips on an empty field ----
    private val GREETINGS = listOf(
        "🙏 Namaste" to "Namaste 🙏 ",
        "🌙 Adaab" to "Adaab 🌙 ",
        "🛕 Vanakkam" to "Vanakkam 🛕 ",
        "⚔️ Sat Sri Akal" to "Sat Sri Akal ⚔️ ",
        "🌼 Nomoshkar" to "Nomoshkar 🌼 "
    )

    fun greetings(): List<Pair<String, String>> = GREETINGS
}
