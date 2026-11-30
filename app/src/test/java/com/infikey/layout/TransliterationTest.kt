package com.infikey.layout

import org.junit.Test
import kotlin.test.assertEquals

class TransliterationTest {

    @Test
    fun unknownLayoutPassesThroughUnchanged() {
        assertEquals("namaste", Transliteration.translate("namaste", "no_such_layout"))
    }

    @Test
    fun `passthrough characters stay in position`() {
        // "2" used to be hoisted to the front of the whole output
        assertEquals("नमस्ते2", Transliteration.translate("namaste2", Layouts.DEVANAGARI))
        // "ng" is one key (ङ): g+r+ee+t+i+ng+s → ग्रीतिङ्स, then 2 in place
        assertEquals("ग्रीतिङ्स2उ", Transliteration.translate("greetings2u", Layouts.DEVANAGARI))
        assertEquals("दोन'त", Transliteration.translate("don't", Layouts.DEVANAGARI))
    }
}
