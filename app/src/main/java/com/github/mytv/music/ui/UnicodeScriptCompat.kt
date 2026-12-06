package com.github.mytv.music.ui

/**
 * 歌词里用到的 Unicode 脚本判断。
 *
 * `Character.UnicodeScript` 从 Android 7.0（API 24）才有，minSdk 23 的设备一解析到它就会
 * `NoClassDefFoundError`。这些区间按 JDK 的 UnicodeScript 数据列出，只保留歌词实际用到的脚本，
 * 不调用任何高 API 字符；二分查找避免逐字判断时扫描整张表。
 */
internal object UnicodeScriptCompat {
    enum class Script { HAN, HIRAGANA, KATAKANA, HANGUL, CYRILLIC, BOPOMOFO }

    private data class Range(val first: Int, val last: Int, val script: Script)

    private val ranges = arrayOf(
        Range(0x02EA, 0x02EB, Script.BOPOMOFO),
        Range(0x0400, 0x0484, Script.CYRILLIC),
        Range(0x0487, 0x052F, Script.CYRILLIC),
        Range(0x1100, 0x11FF, Script.HANGUL),
        Range(0x1C80, 0x1C8A, Script.CYRILLIC),
        Range(0x1D2B, 0x1D2B, Script.CYRILLIC),
        Range(0x1D78, 0x1D78, Script.CYRILLIC),
        Range(0x2DE0, 0x2DFF, Script.CYRILLIC),
        Range(0x2E80, 0x2E99, Script.HAN),
        Range(0x2E9B, 0x2EF3, Script.HAN),
        Range(0x2F00, 0x2FD5, Script.HAN),
        Range(0x3005, 0x3005, Script.HAN),
        Range(0x3007, 0x3007, Script.HAN),
        Range(0x3021, 0x3029, Script.HAN),
        Range(0x302E, 0x302F, Script.HANGUL),
        Range(0x3038, 0x303B, Script.HAN),
        Range(0x3041, 0x3096, Script.HIRAGANA),
        Range(0x309D, 0x309F, Script.HIRAGANA),
        Range(0x30A1, 0x30FA, Script.KATAKANA),
        Range(0x30FD, 0x30FF, Script.KATAKANA),
        Range(0x3105, 0x312F, Script.BOPOMOFO),
        Range(0x3131, 0x318E, Script.HANGUL),
        Range(0x31A0, 0x31BF, Script.BOPOMOFO),
        Range(0x31F0, 0x31FF, Script.KATAKANA),
        Range(0x3200, 0x321E, Script.HANGUL),
        Range(0x3260, 0x327E, Script.HANGUL),
        Range(0x32D0, 0x32FE, Script.KATAKANA),
        Range(0x3300, 0x3357, Script.KATAKANA),
        Range(0x3400, 0x4DBF, Script.HAN),
        Range(0x4E00, 0x9FFF, Script.HAN),
        Range(0xA640, 0xA69F, Script.CYRILLIC),
        Range(0xA960, 0xA97C, Script.HANGUL),
        Range(0xAC00, 0xD7A3, Script.HANGUL),
        Range(0xD7B0, 0xD7C6, Script.HANGUL),
        Range(0xD7CB, 0xD7FB, Script.HANGUL),
        Range(0xF900, 0xFA6D, Script.HAN),
        Range(0xFA70, 0xFAD9, Script.HAN),
        Range(0xFE2E, 0xFE2F, Script.CYRILLIC),
        Range(0xFF66, 0xFF6F, Script.KATAKANA),
        Range(0xFF71, 0xFF9D, Script.KATAKANA),
        Range(0xFFA0, 0xFFBE, Script.HANGUL),
        Range(0xFFC2, 0xFFC7, Script.HANGUL),
        Range(0xFFCA, 0xFFCF, Script.HANGUL),
        Range(0xFFD2, 0xFFD7, Script.HANGUL),
        Range(0xFFDA, 0xFFDC, Script.HANGUL),
        Range(0x16FE2, 0x16FE3, Script.HAN),
        Range(0x16FF0, 0x16FF1, Script.HAN),
        Range(0x1AFF0, 0x1AFF3, Script.KATAKANA),
        Range(0x1AFF5, 0x1AFFB, Script.KATAKANA),
        Range(0x1AFFD, 0x1AFFE, Script.KATAKANA),
        Range(0x1B000, 0x1B000, Script.KATAKANA),
        Range(0x1B001, 0x1B11F, Script.HIRAGANA),
        Range(0x1B120, 0x1B122, Script.KATAKANA),
        Range(0x1B132, 0x1B132, Script.HIRAGANA),
        Range(0x1B150, 0x1B152, Script.HIRAGANA),
        Range(0x1B155, 0x1B155, Script.KATAKANA),
        Range(0x1B164, 0x1B167, Script.KATAKANA),
        Range(0x1E030, 0x1E06D, Script.CYRILLIC),
        Range(0x1E08F, 0x1E08F, Script.CYRILLIC),
        Range(0x1F200, 0x1F200, Script.HIRAGANA),
        Range(0x20000, 0x2A6DF, Script.HAN),
        Range(0x2A700, 0x2B739, Script.HAN),
        Range(0x2B740, 0x2B81D, Script.HAN),
        Range(0x2B820, 0x2CEA1, Script.HAN),
        Range(0x2CEB0, 0x2EBE0, Script.HAN),
        Range(0x2EBF0, 0x2EE5D, Script.HAN),
        Range(0x2F800, 0x2FA1D, Script.HAN),
        Range(0x30000, 0x3134A, Script.HAN),
        Range(0x31350, 0x323AF, Script.HAN),
    )

    private val hanIdeographicRanges = intArrayOf(
        0x3007, 0x3007,
        0x3021, 0x3029,
        0x3038, 0x303A,
        0x3400, 0x4DBF,
        0x4E00, 0x9FFF,
        0xF900, 0xFA6D,
        0xFA70, 0xFAD9,
        0x20000, 0x2A6DF,
        0x2A700, 0x2B739,
        0x2B740, 0x2B81D,
        0x2B820, 0x2CEA1,
        0x2CEB0, 0x2EBE0,
        0x2EBF0, 0x2EE5D,
        0x2F800, 0x2FA1D,
        0x30000, 0x3134A,
        0x31350, 0x323AF,
    )

    fun scriptOf(codePoint: Int): Script? {
        if (codePoint !in 0..0x10FFFF) return null
        var low = 0
        var high = ranges.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val range = ranges[mid]
            when {
                codePoint < range.first -> high = mid - 1
                codePoint > range.last -> low = mid + 1
                else -> return range.script
            }
        }
        return null
    }

    fun isHan(codePoint: Int): Boolean = scriptOf(codePoint) == Script.HAN

    fun isKana(codePoint: Int): Boolean = scriptOf(codePoint).let { it == Script.HIRAGANA || it == Script.KATAKANA }

    fun isHangul(codePoint: Int): Boolean = scriptOf(codePoint) == Script.HANGUL

    fun isCyrillic(codePoint: Int): Boolean = scriptOf(codePoint) == Script.CYRILLIC

    /** `Character.isIdeographic(cp) && Character.UnicodeScript.of(cp) == HAN` 的本地等价判断。 */
    fun isHanIdeographic(codePoint: Int): Boolean = inRanges(codePoint, hanIdeographicRanges)

    private fun inRanges(codePoint: Int, table: IntArray): Boolean {
        if (codePoint !in 0..0x10FFFF) return false
        var low = 0
        var high = table.lastIndex / 2
        while (low <= high) {
            val mid = (low + high) ushr 1
            val first = table[mid * 2]
            val last = table[mid * 2 + 1]
            when {
                codePoint < first -> high = mid - 1
                codePoint > last -> low = mid + 1
                else -> return true
            }
        }
        return false
    }
}
