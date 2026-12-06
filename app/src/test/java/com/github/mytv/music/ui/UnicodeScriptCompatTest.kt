package com.github.mytv.music.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class UnicodeScriptCompatTest {
    @Test
    fun scriptRangesMatchJdkForEveryAssignedCodePoint() {
        for (cp in 0..Character.MAX_CODE_POINT) {
            if (!Character.isDefined(cp)) continue
            val expected = when (Character.UnicodeScript.of(cp)) {
                Character.UnicodeScript.HAN -> UnicodeScriptCompat.Script.HAN
                Character.UnicodeScript.HIRAGANA -> UnicodeScriptCompat.Script.HIRAGANA
                Character.UnicodeScript.KATAKANA -> UnicodeScriptCompat.Script.KATAKANA
                Character.UnicodeScript.HANGUL -> UnicodeScriptCompat.Script.HANGUL
                Character.UnicodeScript.CYRILLIC -> UnicodeScriptCompat.Script.CYRILLIC
                Character.UnicodeScript.BOPOMOFO -> UnicodeScriptCompat.Script.BOPOMOFO
                else -> null
            }
            val actual = UnicodeScriptCompat.scriptOf(cp)
            if (expected != actual) fail("U+%04X: expected $expected, got $actual".format(cp))
        }
    }

    @Test
    fun hanIdeographicRangesMatchJdkForEveryAssignedCodePoint() {
        for (cp in 0..Character.MAX_CODE_POINT) {
            if (!Character.isDefined(cp)) continue
            val expected = Character.isIdeographic(cp) && Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
            val actual = UnicodeScriptCompat.isHanIdeographic(cp)
            if (expected != actual) fail("U+%04X: expected $expected, got $actual".format(cp))
        }
    }

    @Test
    fun rejectsInvalidCodePoints() {
        assertNull(UnicodeScriptCompat.scriptOf(-1))
        assertNull(UnicodeScriptCompat.scriptOf(Character.MAX_CODE_POINT + 1))
        assertFalse(UnicodeScriptCompat.isHan(-1))
        assertFalse(UnicodeScriptCompat.isHanIdeographic(Character.MAX_CODE_POINT + 1))
    }
}
