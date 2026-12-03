package com.infikey.ime

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Dictionary-backed suggestions: completions, next-word prediction and
 * autocorrect. Dictionaries are plain word lists in assets/dicts/<lang>.txt,
 * most-frequent first; learned user words are kept in memory + prefs.
 */
class SuggestionEngine(private val context: Context) {

    companion object {
        const val TAG = "SuggestionEngine"

        /** layout id → dictionary language code */
        val LANG_OF_LAYOUT = mapOf(
            "latin_qwerty" to "en",
            "devanagari" to "hi",
            "bengali" to "bn",
            "tamil" to "ta",
            "telugu" to "te",
            "kannada" to "kn",
            "malayalam" to "ml",
            "gujarati" to "gu",
            "gurmukhi" to "pa",
            "odia" to "or",
            "urdu" to "ur"
        )
        private const val MAX_DICT = 60_000

        // #10: cap unbounded learned structures so a long-lived IME process
        // doesn't grow memory forever. Ceiling: simple LRU eviction by insertion
        // order; upgrade: persist + evict by frequency.
        private const val MAX_USER_WORDS = 5_000
        private const val MAX_BIGRAM_KEYS = 2_000

        /** True when b differs from a by exactly one substitution, insertion or deletion. */
        fun dist1(a: String, b: String): Boolean {
            if (a == b) return false
            if (a.length == b.length) {
                var diff = 0
                for (i in a.indices) if (a[i] != b[i] && ++diff > 1) return false
                return diff == 1
            }
            val (shorter, longer) = if (a.length < b.length) a to b else b to a
            if (longer.length - shorter.length != 1) return false
            var i = 0
            var j = 0
            var skipped = false
            while (i < shorter.length && j < longer.length) {
                if (shorter[i] == longer[j]) { i++; j++ }
                else if (!skipped) { skipped = true; j++ }
                else return false
            }
            return true
        }
    }

    data class Entry(val word: String, val freq: Int)

    @Volatile
    private var lang: String = "en"

    private val words = LinkedHashMap<String, Int>(1024)
    private val bigrams = LinkedHashMap<String, MutableList<Pair<String, Int>>>() // "a b" → [(next, count)]
    private val userWords = LinkedHashMap<String, Int>()

    /** word → correction (null = none found). correct() runs on the UI thread
     *  per committed word — without the cache every unknown word rescans. */
    private val correctCache = HashMap<String, String?>()

    fun currentLang() = lang

    fun loadForLayout(layoutId: String) {
        val target = LANG_OF_LAYOUT[layoutId] ?: "en"
        if (target == lang && words.isNotEmpty()) return
        lang = target
        words.clear()
        runCatching {
            context.assets.open("dicts/$target.txt").use { ins ->
                BufferedReader(InputStreamReader(ins, Charsets.UTF_8)).useLines { lines ->
                    var rank = 0
                    for (line in lines) {
                        val w = line.trim().lowercase()
                        if (w.isEmpty() || w.contains(' ')) continue
                        if (words.size >= MAX_DICT) break
                        // earlier in file = more frequent; keep first (max) rank
                        words.putIfAbsent(w, MAX_DICT - rank)
                        rank++
                    }
                }
            }
            loadLearned()
        }.onFailure { Log.w(TAG, "dict $target not loadable", it) }
    }

    // ---- user learning ----

    private fun loadLearned() {
        val sp = context.getSharedPreferences("infikey", Context.MODE_PRIVATE)
        sp.getStringSet("learned_$lang", emptySet())?.forEach { userWords[it.lowercase()] = MAX_DICT + 100 }
    }

    fun learn(word: String) {
        val w = word.trim().lowercase()
        if (w.isEmpty() || w.contains(' ')) return
        val isNew = !userWords.containsKey(w)
        userWords[w] = (userWords[w] ?: MAX_DICT) + 1
        if (userWords.size > MAX_USER_WORDS) userWords.remove(userWords.keys.first())
        // only persist on first sight: the prefs set tracks membership, not count
        if (isNew) {
            val sp = context.getSharedPreferences("infikey", Context.MODE_PRIVATE)
            val set = sp.getStringSet("learned_$lang", emptySet())?.toMutableSet() ?: mutableSetOf()
            set.add(w)
            sp.edit().putStringSet("learned_$lang", set).apply()
        }
    }

    fun forget(word: String) {
        val w = word.trim().lowercase()
        userWords.remove(w)
        val sp = context.getSharedPreferences("infikey", Context.MODE_PRIVATE)
        val set = sp.getStringSet("learned_$lang", emptySet())?.toMutableSet() ?: mutableSetOf()
        set.remove(w)
        sp.edit().putStringSet("learned_$lang", set).apply()
    }

    /** Drops everything learned that is still held in memory (the "wipe" tap
     *  clears prefs, but this session's in-RAM words otherwise survived). */
    fun clearLearned() {
        userWords.clear()
        bigrams.clear()
    }

    fun knows(word: String): Boolean {
        val w = word.trim().lowercase()
        return userWords.containsKey(w) || words.containsKey(w)
    }

    // ---- lookups ----

    private fun freq(word: String): Int {
        val w = word.lowercase()
        return userWords[w] ?: words[w] ?: 0
    }

    /** Completions for a partially typed word + top next-word predictions. */
    fun suggest(currentWord: String, prevWord: String?, max: Int = 3): List<String> {
        val typed = currentWord.trim()
        val out = LinkedHashSet<String>()
        if (typed.isEmpty()) {
            if (prevWord != null) {
                bigrams[prevWord.lowercase()]?.sortedByDescending { it.second }
                    ?.take(max)?.forEach { out.add(it.first) }
            }
            if (out.isEmpty()) out.addAll(topWords(max))
            return out.toList()
        }
        val lower = typed.lowercase()
        // exact prefix completions first
        var scanned = 0
        synchronized(words) {
            for ((w, f) in words) {
                if (scanned++ > 20_000) break
                if (w.startsWith(lower) && w != lower) out.add(w)
                if (out.size >= max * 4) break
            }
        }
        userWords.keys.filter { it.startsWith(lower) && it != lower }.forEach { out.add(it) }
        if (typed.isNotEmpty()) out.add(typed) // keep raw typing as first-class option
        // rank: learned words, then dictionary rank, then alphabetical
        return out.sortedWith(
            compareByDescending<String> { userWords.containsKey(it.lowercase()) }
                .thenByDescending { freq(it) }
                .thenBy { it.length }
        ).take(max).map {
            if (typed.first().isUpperCase()) it.replaceFirstChar { c -> c.uppercaseChar() } else it
        }
    }

    private fun topWords(n: Int): List<String> {
        synchronized(words) {
            return words.entries.take(300).sortedByDescending { it.value }.take(n).map { it.key }
        }
    }

    /** Minimal edit-distance-1 correction. Cached and budget-capped: the
     *  caller runs on the UI thread per committed word. */
    fun correct(word: String): String? {
        if (word.isEmpty() || knows(word)) return null
        if (correctCache.containsKey(word)) return correctCache[word]
        val w = word.lowercase()
        val len = w.length
        var best: Pair<String, Int>? = null
        // scan budget: dist1 over all 60 000 entries per word janks typing;
        // budget keeps the worst case bounded, the cache removes repeats
        var budget = 15_000
        synchronized(words) {
            for ((cand, f) in words) {
                if (--budget <= 0) break
                if (kotlin.math.abs(cand.length - len) > 1) continue
                if (dist1(w, cand)) {
                    if (best == null || f > best!!.second) best = cand to f
                }
            }
        }
        // keep the user's capitalisation: "Hello" at a sentence start must
        // not be "corrected" into lowercase "hello"
        val fix = best?.first?.let { c ->
            if (word.first().isUpperCase()) c.replaceFirstChar { it.uppercaseChar() } else c
        }
        if (correctCache.size > 256) correctCache.remove(correctCache.keys.first())
        correctCache[word] = fix
        return fix
    }

    /** Learn a bigram from committed text for next-word prediction. */
    fun learnBigram(prev: String, next: String) {
        val key = prev.trim().lowercase()
        val nxt = next.trim().lowercase()
        if (key.isEmpty() || nxt.isEmpty()) return
        bigrams.getOrPut(key) { mutableListOf() }.let { list ->
            val existing = list.firstOrNull { it.first == nxt }
            if (existing != null) list[list.indexOf(existing)] = nxt to existing.second + 1
            else list.add(nxt to 1)
            if (list.size > 20) list.removeAt(0)
        }
        if (bigrams.size > MAX_BIGRAM_KEYS) bigrams.remove(bigrams.keys.first())
    }

    /** Adds dictionary letters for glide scoring. The finger crossed the keys
     *  in an ORDER — the old unordered bag-of-letters match scored any anagram
     *  of the path, so random words beat the intended one. A candidate now
     *  must contain the path as a (nearly) ordered greedy subsequence;
     *  dictionary rank and a first-letter bonus break ties. */
    fun scoreGlide(letters: List<String>, max: Int = 3): List<String> {
        if (letters.size < 2) return emptyList()
        val path = letters.map { it.lowercase().first() }
        val result = mutableListOf<Pair<String, Int>>()
        var budget = 20_000
        synchronized(words) {
            for ((w, f) in words) {
                if (--budget <= 0) break
                var pi = 0
                for (c in w) if (pi < path.size && c == path[pi]) pi++
                if (pi * 10 < path.size * 7) continue // ≥70 % of the path in order
                result.add(w to f + pi * 10 + if (w[0] == path[0]) 40 else 0)
                if (result.size > 300) break
            }
        }
        return result.sortedByDescending { it.second }.take(max).map { it.first }
    }
}
