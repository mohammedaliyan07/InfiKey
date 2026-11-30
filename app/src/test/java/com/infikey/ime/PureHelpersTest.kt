package com.infikey.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure text helpers — no Android dependencies, so they run as plain JVM tests. */
class SmartTextTest {

    @Test
    fun `calculator evaluates with precedence`() {
        assertEquals("84", SmartText.calc("=12*(3+4)"))
        assertEquals("7", SmartText.calc("=2+2+3"))
        assertEquals("3.5", SmartText.calc("=7/2"))
        // '%' divides per the operator spec (it used to be modulo)
        assertEquals("9.4286", SmartText.calc("=10 % 7 + 8"))
    }

    @Test
    fun `calculator reads x X times and percent as multiply divide`() {
        assertEquals("15", SmartText.calc("5x3"))
        assertEquals("15", SmartText.calc("5X3"))
        assertEquals("15", SmartText.calc("5×3"))
        assertEquals("5", SmartText.calc("10%2"))
        assertEquals("4", SmartText.calc("8÷2"))
        // mixed aliases keep precedence: 10×7÷2+8 = 43
        assertEquals("43", SmartText.calc("10x7%2+8"))
        // words that merely contain an x never become numbers
        assertNull(SmartText.calc("box"))
        assertNull(SmartText.calc("max"))
    }

    @Test
    fun `unary minus binds to its operand`() {
        assertEquals("-6", SmartText.calc("=3*-2"))
        assertEquals("-2", SmartText.calc("=-5+3"))
        assertEquals("7", SmartText.calc("=5--2"))
        assertEquals("-14", SmartText.calc("=(3+4)*-2"))
    }

    @Test
    fun `calculator reads leading dot decimals and rejects broken ones`() {
        // the tokenizer used to skip a lone dot: ".5+1" evaluated as "5+1" = 6
        assertEquals("1.5", SmartText.calc(".5+1"))
        assertEquals("1", SmartText.calc("0.5x2"))
        // stray dots and adjacent literals are garbage — rejected, never guessed
        assertNull(SmartText.calc("5..2+1"))
        assertNull(SmartText.calc("1.2.3+4"))
        assertNull(SmartText.calc("..5+1"))
    }

    @Test
    fun `calculator rejects garbage`() {
        assertNull(SmartText.calc("=abc"))
        assertNull(SmartText.calc("=1/0"))
        assertNull(SmartText.calc("hello"))
        assertNull(SmartText.calc("="))
    }

    @Test
    fun `lakh groups Indian style`() {
        assertEquals("500", SmartText.lakh("500"))
        assertEquals("12,34,567", SmartText.lakh("1234567"))
        assertEquals("1,00,000", SmartText.lakh("100000"))
        assertEquals("-12,34,567", SmartText.lakh("-1234567"))
    }

    @Test
    fun `safe grapheme delete keeps emoji clusters whole`() {
        assertEquals(4, SmartText.clusterLen("\uD83D\uDC4B\uD83C\uDFFD"))          // 👋🏽 base + skin tone
        assertEquals(3, SmartText.clusterLen("✋\uD83C\uDFFD"))                       // ✋🏽 BMP base + skin tone
        assertEquals(4, SmartText.clusterLen("\uD83C\uDDEE\uD83C\uDDF3"))          // 🇮🇳 two regional indicators
        assertEquals(4, SmartText.clusterLen("\uD83C\uDDEE\uD83C\uDDF3\uD83C\uDDFA\uD83C\uDDF8")) // one flag of two
        assertEquals(3, SmartText.clusterLen("1\uFE0F\u20E3"))                      // 1️⃣ keycap
        assertEquals(2, SmartText.clusterLen("❤\uFE0F"))                            // ❤️
        assertEquals(8, SmartText.clusterLen("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67")) // 👨‍👩‍👧
        assertEquals(2, SmartText.clusterLen("\uD83D\uDE42"))                       // 🙂 plain pair
        assertEquals(1, SmartText.clusterLen("e"))
        assertEquals(2, SmartText.clusterLen("की"))                                  // base + matra
        assertEquals(4, SmartText.clusterLen("नमस्ते"))                              // स्ते = one grapheme
        assertEquals(3, SmartText.clusterLen("क्क"))                                 // consonant+virama+consonant
    }
}

class UnicodeStylesTest {

    @Test
    fun `normal passes text through`() {
        assertEquals("Ab9", UnicodeStyles.transform("Ab9", 0))
    }

    @Test
    fun `bold maps letters to math alphanumerics`() {
        assertEquals("\uD835\uDC00", UnicodeStyles.transform("A", 1)) // U+1D400 MATHEMATICAL BOLD CAPITAL A
        assertEquals("\uD835\uDC00\uD835\uDC1B", UnicodeStyles.transform("Ab", 1))
    }

    @Test
    fun `fullwidth maps ascii`() {
        assertEquals("ａ", UnicodeStyles.transform("a", 10)) // U+FF41 FULLWIDTH SMALL A
        assertEquals("９", UnicodeStyles.transform("9", 10))
    }

    @Test
    fun `unknown characters survive every style`() {
        val styled = UnicodeStyles.transform("héllo!", 7) // double-struck
        assertTrue("é survives", styled.contains('é'))
        assertTrue("! survives", styled.contains('!'))
    }

    @Test
    fun `index wraps around the catalog`() {
        assertEquals(UnicodeStyles.name(15), UnicodeStyles.name(0))
    }
}

class ClipboardSensitivityTest {

    @Test
    fun `passwords otps and tokens are sensitive`() {
        assertTrue(ClipboardHistory.isSensitiveText("Your OTP is 432917"))
        assertTrue(ClipboardHistory.isSensitiveText("password: hunter2"))
        assertTrue(ClipboardHistory.isSensitiveText("api token = ghp_abcdef"))
    }

    @Test
    fun `ordinary text is not flagged`() {
        assertFalse(ClipboardHistory.isSensitiveText("see you at the cafe"))
        assertFalse(ClipboardHistory.isSensitiveText("total comes to 45 dollars"))
        assertFalse(ClipboardHistory.isSensitiveText("1234"))
    }
}

class SuggestionEngineDist1Test {

    @Test
    fun `one substitution`() {
        assertTrue(SuggestionEngine.dist1("cat", "bat"))
        assertFalse(SuggestionEngine.dist1("cat", "dog"))
    }

    @Test
    fun `one insertion or deletion`() {
        assertTrue(SuggestionEngine.dist1("cat", "cats"))
        assertTrue(SuggestionEngine.dist1("cats", "cat"))
        assertTrue(SuggestionEngine.dist1("cat", "cart"))
        assertFalse(SuggestionEngine.dist1("cat", "cares"))
    }

    @Test
    fun `identical words are not a correction`() {
        assertFalse(SuggestionEngine.dist1("cat", "cat"))
        assertFalse(SuggestionEngine.dist1("ABC", "abc"))
    }
}
