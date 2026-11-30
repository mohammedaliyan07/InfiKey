package com.infikey.layout

import org.junit.Test
import kotlin.test.assertEquals

class TransliterationTest {

    @Test
    fun unknownLayoutPassesThroughUnchanged() {
        assertEquals("namaste", Transliteration.translate("namaste", "no_such_layout"))
    }
}
