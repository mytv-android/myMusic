package com.github.mytv.music.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 按钮、标签、菜单项要用 FocusButtons.kt 里的同名版本：直接引 Material3 的，电视上焦点落上去就不会反色。 */
class FocusButtonImportsTest {
    private val wrapped = listOf(
        "AssistChip", "Button", "DropdownMenuItem", "FilledIconButton", "FilledTonalButton", "FilledTonalIconButton",
        "FilterChip", "IconButton", "IconToggleButton", "OutlinedButton", "TextButton", "ToggleButton",
    )

    @Test
    fun `screens use the focus aware buttons`() {
        val root = File("src/main/java/com/github/mytv/music/ui")
        val files = root.walkTopDown().filter { it.extension == "kt" && it.name != "FocusButtons.kt" }.toList()
        assertTrue("没找到界面代码：${root.absolutePath}", files.size > 50)
        val direct = Regex("""androidx\.compose\.material3\.(${wrapped.joinToString("|")})\b""")
        val star = Regex("""import androidx\.compose\.material3\.\*""")
        assertEquals(
            emptyList<String>(),
            files.flatMap { file ->
                file.readLines().filter { direct.containsMatchIn(it) || star.containsMatchIn(it) }.map { "${file.name}: ${it.trim()}" }
            },
        )
    }
}
