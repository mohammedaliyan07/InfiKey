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
        assertEquals("11", SmartText.calc("=10 % 7 + 8"))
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
