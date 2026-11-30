package com.infikey.layout

import org.junit.Assert.assertEquals
import org.junit.Test

/** The per-script tables claim identical shapes — hold them to it. */
class TransliterationTablesTest {

    @Test
    fun `every scheme has 33 consonants and 12 vowels and 12 matras`() {
        for (s in Transliteration.schemes()) {
            assertEquals("${s.id} consonants", 33, s.cons.size)
            assertEquals("${s.id} vowels", 12, s.vowels.size)
            assertEquals("${s.id} matras", 12, s.matras.size)
        }
    }

    @Test
    fun `namaste maps to devanagari with virama in the cluster`() {
        assertEquals("नमस्ते", Transliteration.translate("namaste", Layouts.DEVANAGARI))
    }

    @Test
    fun `vowel after consonant becomes a matra not an independent vowel`() {
        assertEquals("की", Transliteration.translate("kee", Layouts.DEVANAGARI))
    }
}
