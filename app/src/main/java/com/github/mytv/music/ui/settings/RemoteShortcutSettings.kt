package com.github.mytv.music.ui.settings

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.RemoteShortcut
import com.github.mytv.music.data.RemoteShortcutAction
import com.github.mytv.music.data.isBindableRemoteShortcutKey
import com.github.mytv.music.data.remoteShortcutKeyLabel
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.IconTone
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.SegmentedGroup
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.tvFocusRing

/** 遥控器快捷指令列表：每条显示按键、短按 / 长按和动作，行尾可删除；最后一行是「添加快捷指令」。 */
@Composable
internal fun RemoteShortcutRows(
    shortcuts: List<RemoteShortcut>,
    onAdd: () -> Unit,
    onRemove: (RemoteShortcut) -> Unit,
) {
    SegmentedGroup {
        shortcuts.forEachIndexed { index, shortcut ->
            val keyLabel = remoteShortcutKeyLabel(shortcut.keyCode)
            val pressLabel = if (shortcut.longPress) "长按" else "短按"
            ListRow(
                title = "$keyLabel · $pressLabel",
                index = index,
                count = shortcuts.size + 1,
                onClick = null,
                value = shortcut.action.label,
                trailing = {
                    IconButton(
                        onClick = { onRemove(shortcut) },
                        modifier = Modifier.tvFocusRing(CircleShape),
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            "删除快捷指令：$pressLabel$keyLabel → ${shortcut.action.label}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        }
        ListRow(
            title = "添加快捷指令",
            index = shortcuts.size,
            count = shortcuts.size + 1,
            onClick = onAdd,
            icon = Icons.Filled.Add,
            iconTone = IconTone.Primary,
        )
    }
}

/**
 * 两步添加：先选动作和按法，再按一下遥控器上的键完成绑定。
 * 捕获按键时对话框拿到焦点，方向键、确定等留给导航的键会被吃掉并提示换一个；返回键取消。
 */
@Composable
internal fun RemoteShortcutAddDialog(
    onBind: (keyCode: Int, longPress: Boolean, action: RemoteShortcutAction) -> Unit,
    onDismiss: () -> Unit,
) {
    var action by remember { mutableStateOf(RemoteShortcutAction.PlayPause) }
    var longPress by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    if (!capturing) {
        val actionFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { actionFocus.requestFocusWithRetry() }
        AppAlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("添加快捷指令") },
            text = {
                Column(
                    Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("执行动作", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    ConnectedToggleGroup(
                        options = RemoteShortcutAction.entries,
                        selected = action,
                        onSelect = { action = it },
                        label = { it.label },
                        selectedFocus = actionFocus,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("按键方式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    ConnectedToggleGroup(
                        options = listOf(false, true),
                        selected = longPress,
                        onSelect = { longPress = it },
                        label = { if (it) "长按" else "短按" },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "下一步后按下遥控器上的按键完成绑定。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { capturing = true },
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Text("下一步：按键") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
            },
        )
        return
    }
    RemoteKeyCaptureDialog(action, longPress, onBind, onDismiss)
}

@Composable
private fun RemoteKeyCaptureDialog(
    action: RemoteShortcutAction,
    longPress: Boolean,
    onBind: (keyCode: Int, longPress: Boolean, action: RemoteShortcutAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val keyFocus = remember { FocusRequester() }
    var rejected by remember { mutableStateOf(false) }
    // 按下瞬间的回调要用最新一份，避免重组间隙拿到旧值
    val currentOnBind by rememberUpdatedState(onBind)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(Unit) { keyFocus.requestFocusWithRetry() }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("按下遥控器按键") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${if (longPress) "长按" else "短按"} → ${action.label}")
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .tvFocusRing(RoundedCornerShape(16.dp), scale = 1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .focusRequester(keyFocus)
                        .onPreviewKeyEvent { event ->
                            val native = event.nativeKeyEvent
                            if (native.keyCode == KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyDown && native.repeatCount == 0) {
                                if (isBindableRemoteShortcutKey(native.keyCode)) {
                                    currentOnBind(native.keyCode, longPress, action)
                                } else {
                                    rejected = true
                                }
                            }
                            true
                        }
                        .focusable(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (rejected) "这个键留给导航，请换一个" else "等待按键…",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (rejected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "方向键、确定、返回、音量、主页和电源键不能绑定；按返回键取消。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
        },
    )
}
