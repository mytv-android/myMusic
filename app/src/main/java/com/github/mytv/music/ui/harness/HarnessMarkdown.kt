package com.github.mytv.music.ui.harness

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.rememberMarkdownState

/** 助手回复按 GFM 渲染；解析期间保留上一版内容，避免流式输出时闪烁。 */
@Composable
internal fun HarnessMarkdown(
    text: String,
    modifier: Modifier = Modifier,
) {
    val markdownState = rememberMarkdownState(text, retainState = true)
    val typography = MaterialTheme.typography
    val body = typography.bodyLarge
    val boldBody = body.copy(fontWeight = FontWeight.Bold)

    Markdown(
        markdownState = markdownState,
        colors = markdownColor(text = MaterialTheme.colorScheme.onSurface),
        typography = markdownTypography(
            h1 = typography.titleLarge,
            h2 = typography.titleMedium,
            h3 = typography.titleSmall,
            h4 = boldBody,
            h5 = boldBody,
            h6 = boldBody,
            text = body,
            code = typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            inlineCode = body.copy(fontFamily = FontFamily.Monospace),
            quote = typography.bodyMedium,
            paragraph = body,
            ordered = body,
            bullet = body,
            list = body,
            table = typography.bodyMedium,
            alertTitle = boldBody,
        ),
        modifier = modifier,
        error = { errorModifier ->
            Text(text, modifier = errorModifier, style = body)
        },
    )
}
