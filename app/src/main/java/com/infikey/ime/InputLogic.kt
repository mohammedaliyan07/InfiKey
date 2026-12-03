package com.infikey.ime

import android.view.inputmethod.InputConnection
import com.infikey.layout.Transliteration
import com.infikey.prefs.Prefs

/**
 * All text mutation between the keyboard and the focused field:
 * composing region, autocorrect, transliteration preview, macro expansion,
 * auto-caps and word-aware backspace.
 */
class InputLogic(private val prefs: Prefs, private val suggestions: SuggestionEngine) {

    companion object {
        private const val MACRO_PREFIX = "/"
        private const val MAX_COMPOSING = 40
    }

    private var ic: InputConnection? = null
    private var composing = StringBuilder()
    private var prevWord: String? = null

    /** #12/#77 — nothing learned, predicted or stored while incognito. */
    @Volatile
    var incognito: Boolean = false

    /** Password/PIN fields: type exactly what was tapped, with no composing or correction. */
    @Volatile
    var literal: Boolean = false

    /** #45 — script of the last committed word (layout id or null). */
    var lastScriptHint: String? = null

    // #53 — undo history: recently deleted chunks, newest last; redo holds
    // the chunks undo() restored so they can be re-deleted (#9)
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var lastUndoPushAt = 0L

    fun undoAvailable(): Boolean = undoStack.isNotEmpty()
    fun redoAvailable(): Boolean = redoStack.isNotEmpty()

    /**
     * Deletes come in bursts (hold-backspace repeats, swipe-to-delete) —
     * coalesce pushes within 700 ms into one chunk so one undo restores one
     * burst instead of one character. A fresh delete invalidates the redo
     * branch (standard undo semantics).
     */
    fun pushUndo(chunk: String) {
        if (chunk.isBlank()) return
        val now = System.currentTimeMillis()
        redoStack.clear()
        if (now - lastUndoPushAt < 700 && undoStack.isNotEmpty())
            undoStack.addLast(undoStack.removeLast() + chunk)
        else
            undoStack.addLast(chunk)
        if (undoStack.size > 20) undoStack.removeFirst()
        lastUndoPushAt = now
    }

    /** Undo = restore the last deleted chunk right before the cursor. */
    fun undo(): String? {
        val conn = ic ?: return null
        val chunk = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(chunk)
        conn.commitText(chunk, 1)
        return chunk
    }

    /** Redo = re-delete exactly what undo restored (grapheme-exact, since the
     *  chunk was taken verbatim from the field when it was deleted). */
    fun redo(): String? {
        val conn = ic ?: return null
        val chunk = redoStack.removeLastOrNull() ?: return null
        if (composing.isNotEmpty() ||
            conn.getTextBeforeCursor(chunk.length, 0)?.toString() != chunk
        ) {
            redoStack.addLast(chunk) // can't re-delete right now — keep it pending
            return null
        }
        conn.deleteSurroundingText(chunk.length, 0)
        undoStack.addLast(chunk) // straight re-push: no coalescing, no redo invalidation
        lastUndoPushAt = 0L
        return chunk
    }

    /** Called by the service whenever the editor or cursor moves. */
    fun attach(connection: InputConnection?, keepComposing: Boolean = false) {
        ic = connection
        if (!keepComposing) {
            finishComposing()
            prevWord = null
        }
    }

    fun composingText(): String = composing.toString()
    fun previousWord(): String? = prevWord
    fun hasComposing(): Boolean = composing.isNotEmpty()

    private fun finishComposing() {
        if (composing.isNotEmpty() && ic != null) {
            ic?.finishComposingText()
            commitToHistory(composing.toString())
        }
        composing.clear()
    }

    private fun commitToHistory(word: String) {
        if (incognito) return
        val w = word.trim()
        SmartText.scriptOf(w)?.let { lastScriptHint = it }
        if (w.isNotEmpty()) {
            suggestions.learn(w)
            prevWord?.let { suggestions.learnBigram(it, w) }
            prevWord = w
        }
    }

    fun commitChar(c: Char) = commitString(c.toString())

    fun commitString(text: String, finish: Boolean = true) {
        if (finish) finishComposing()
        ic?.commitText(text, 1)
    }

    /** What the field actually displays for the current composing buffer
     *  (raw latin, or the transliteration preview of a different length). */
    private fun composingInField(): String =
        if (translitActive()) Transliteration.translate(composing.toString(), prefs.translitLang)
        else composing.toString()

    /**
     * The field can change behind our back: chat apps wipe the text box the
     * moment a message is sent, so the composing span vanishes while our
     * buffer still holds the word — the NEXT keystroke then setComposingText()
     * wrote the whole PREVIOUS message back into the field ("sent Hi, typing
     * the next message resurrected Hi"). When the text right before the
     * cursor no longer matches what we believe we are composing, drop the
     * stale buffer instead of writing it back. Returns true when dropped.
     */
    fun resyncStale(): Boolean {
        if (composing.isEmpty()) return false
        val inField = composingInField()
        val before = ic?.getTextBeforeCursor(inField.length, 0)?.toString().orEmpty()
        if (before == inField) return false
        composing.clear()
        prevWord = null
        return true
    }

    /** A letter key was pressed. */
    fun appendLetter(c: String) {
        val conn = ic ?: return
        if (literal) { // password fields: no composing region, no correction
            conn.commitText(c, 1)
            return
        }
        resyncStale() // a wiped field must not resurrect the last message
        if (composing.length >= MAX_COMPOSING) {
            finishComposing()
        }
        composing.append(c)
        setComposing(composing.toString())
    }

    private fun translitActive(): Boolean =
        prefs.translitLang.isNotEmpty() && Transliteration.supports(prefs.translitLang)

    /** Writes the composing region, showing the translit preview when active. */
    private fun setComposing(text: String) {
        val conn = ic ?: return
        if (translitActive() && text.any { it.isLetter() && it.code < 0x0900 }) {
            conn.setComposingText(Transliteration.translate(text, prefs.translitLang), 1)
        } else {
            conn.setComposingText(text, 1)
        }
    }

    /** Space / punctuation ends the current word: applies autocorrect + translit commit. */
    fun commitCurrentWord(replacement: String = " ") {
        val conn = ic ?: return
        resyncStale()
        val raw = composing.toString()
        if (raw.isEmpty()) {
            ic?.commitText(replacement, 1)
            return
        }
        // autocorrect runs a dictionary scan — do it once, not twice;
        // punctuation is set aside first so "'don't,'" keeps its quotes+comma
        val word = TextRules.splitWord(raw)
        val fixed = if (!literal && !translitActive() && prefs.autoCorrect && TextRules.isCorrectable(word.core))
            suggestions.correct(word.core)?.let { TextRules.matchCase(word.core, it) } else null
        val core = fixed ?: word.core
        val final = when {
            translitActive() -> Transliteration.translate(raw, prefs.translitLang)
            else -> word.lead + core + word.trail
        }
        // The field displays either the raw composing text or (translit) its
        // preview. End the region, remove exactly what it showed, then commit
        // the final word once — finishComposing alone left the raw text in the
        // field and the commit appended the corrected word AGAIN: every word
        // was written doubled.
        val inField = composingInField()
        conn.finishComposingText()
        val shown = conn.getTextBeforeCursor(inField.length, 0)?.toString().orEmpty()
        if (shown == inField) conn.deleteSurroundingText(inField.length, 0)
        ic?.commitText(final, 1)
        commitToHistory(if (translitActive()) TextRules.splitWord(final).core else core)
        composing.clear()
        if (replacement.isNotEmpty()) ic?.commitText(replacement, 1)
    }

    /** Double-space period: swaps the space the first tap inserted for ". ".
     *  Only after a word-ish char — "( " and ". " must not become ".( "/ "..". */
    fun commitPeriod() {
        val conn = ic ?: return
        val before = conn.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (before == " " || TextRules.doubleSpaceApplies(before)) conn.deleteSurroundingText(1, 0)
        conn.commitText(". ", 1)
    }

    /** Smart backspace: kill composing char first, else delete one grapheme cluster. */
    fun backspace() {
        val conn = ic ?: return
        if (composing.isNotEmpty() && !resyncStale()) {
            composing.deleteCharAt(composing.length - 1)
            setComposing(composing.toString()) // keep the translit preview, not raw latin
            return
        }
        if (deleteSelection(conn)) return
        val before = conn.getTextBeforeCursor(12, 0)?.toString() ?: ""
        if (before.isEmpty()) return
        // safe grapheme delete (#19): emoji / Indic clusters stay whole when on
        val n = if (prefs.feature("cursor_cluster")) SmartText.clusterLen(before)
        else if (Character.isLowSurrogate(before.last())) 2 else 1
        val count = n.coerceAtMost(before.length)
        pushUndo(before.takeLast(count)) // plain backspace feeds the undo stack too (#9)
        conn.deleteSurroundingText(count, 0)
    }

    /** Selected text is deleted whole — backwards delete never splits it. */
    private fun deleteSelection(conn: InputConnection): Boolean {
        val selected = conn.getSelectedText(0)
        if (selected.isNullOrEmpty()) return false
        pushUndo(selected.toString())
        conn.commitText("", 1)
        return true
    }

    fun deleteWord() {
        val conn = ic ?: return
        resyncStale()
        if (composing.isNotEmpty()) {
            pushUndo(composing.toString())
            composing.clear()
            conn.setComposingText("", 1)
            return
        }
        if (deleteSelection(conn)) return
        val before = conn.getTextBeforeCursor(80, 0) ?: ""
        val trimmed = before.trimEnd()
        val cut = before.length - trimmed.length // trailing spaces to remove
        val wordLen = trimmed.length - (trimmed.lastIndexOfAny(charArrayOf(' ', '\n', '\t')) + 1)
        if (wordLen > 0) pushUndo(trimmed.substring(trimmed.length - wordLen))
        conn.deleteSurroundingText(wordLen + cut, 0)
    }

    /** ENTER after "1. " or "- " continues the list automatically (#33). */
    fun listContinuation(): String? {
        val conn = ic ?: return null
        val before = conn.getTextBeforeCursor(200, 0) ?: return null
        val nl = before.lastIndexOf('\n')
        val line = if (nl >= 0) before.substring(nl + 1) else before
        val numbered = Regex("^(\\s*)(\\d+)[.)]\\s+").find(line)
        return when {
            numbered != null ->
                numbered.groupValues[1] + ((numbered.groupValues[2].toIntOrNull() ?: 0) + 1) + ". "
            Regex("^\\s*[-*•]\\s+").containsMatchIn(line) -> "- "
            else -> null
        }
    }

    /** Accepts a suggestion, replacing the composing word. */
    fun acceptSuggestion(word: String) {
        val conn = ic ?: return
        resyncStale()
        if (composing.isNotEmpty()) {
            // remove exactly what the region displayed — raw latin or the
            // translit preview (different lengths); a blind
            // deleteSurroundingText(composing.length) ate a char of the
            // previous word in translit mode
            val inField = composingInField()
            conn.finishComposingText()
            val shown = conn.getTextBeforeCursor(inField.length, 0)?.toString().orEmpty()
            if (shown == inField) conn.deleteSurroundingText(inField.length, 0)
        }
        ic?.commitText(word, 1)
        composing.clear()
        commitToHistory(word)
    }

    /** Caps state for the next letter: start of sentence or after ". ". */
    fun shouldAutoCap(): Boolean {
        val conn = ic ?: return false
        val before = conn.getTextBeforeCursor(3, 0) ?: return false
        if (before.isEmpty()) return true
        val trimmed = before.trimEnd()
        if (trimmed.isEmpty()) return true
        val last = trimmed.last()
        return last == '.' || last == '!' || last == '?' || last == '\n' ||
            (trimmed.length >= 2 && last == ' ' && trimmed[trimmed.length - 2] in ".!?")
    }

    /** Expands "/macro" when the user commits space after it. Returns true if expanded. */
    fun tryMacro(): Boolean {
        val raw = composing.toString()
        if (!raw.startsWith(MACRO_PREFIX) || raw.length < 2) return false
        val template = prefs.readMacros()[raw] ?: return false
        // #47 — {{name}}/{{email}}/{{phone}}/{{address}}/{{date}}/{{time}} resolve
        // from saved facts; unknown placeholders pass through untouched.
        val expanded = template.replace(Regex("\\{\\{(\\w+)}}")) { match ->
            val key = match.groupValues[1].lowercase()
            when (key) {
                "date" -> java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.ENGLISH).format(java.util.Date())
                "time" -> java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
                else -> prefs.facts()[key] ?: match.value
            }
        }
        composing.clear()
        ic?.setComposingText("", 1)
        ic?.commitText(expanded, 1)
        return true
    }

    fun reset() {
        composing.clear()
        prevWord = null
    }
}
