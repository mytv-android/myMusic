package com.github.mytv.music.ui.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.tvFocusRing

/** 电视端整行都是操作目标，搜索框向下会自然落到它，再向下才是歌单行。 */
@Composable
internal fun ImportSelectionHeader(
    summary: String,
    actionLabel: String,
    onAction: () -> Unit,
    enabled: Boolean,
    tv: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!tv) {
        SectionLabel(summary, modifier) {
            TextButton(onClick = onAction, enabled = enabled) { Text(actionLabel) }
        }
        return
    }
    TextButton(
        onClick = onAction,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 12.dp, end = 4.dp, bottom = 8.dp)
            .tvFocusRing(RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            summary,
            Modifier.weight(1f).semantics { heading() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(12.dp))
        Text(actionLabel, maxLines = 1)
    }
}
