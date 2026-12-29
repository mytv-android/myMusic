package com.github.mytv.music.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties

/** Dialog / Popup 是独立窗口，主窗口根节点的点按检测覆盖不到，统一在各自内容容器上补一层。 */
@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties(),
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.appTapHaptics(),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation,
        properties = properties,
    )
}

@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        Box(Modifier.appTapHaptics()) { content() }
    }
}

@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 电视：菜单关闭后把遥控器焦点还给展开它的那个按钮。
     * 菜单在独立 Popup 窗口里，关闭后主窗口不会自动回到原来的焦点，不还回去 Direction 键会落空、页面切不动。
     */
    restoreFocus: FocusRequester? = null,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    // 和 Material3 DropdownMenu 的默认保持一致：可聚焦的弹窗窗口才能收到遥控器方向键和确认键
    properties: PopupProperties = PopupProperties(focusable = true),
    shape: Shape = MenuDefaults.shape,
    /** 不指定时用菜单自己的默认底色；放在里面取，触发它的那一行正反着色时不会带进来。 */
    containerColor: Color = Color.Unspecified,
    tonalElevation: Dp = MenuDefaults.TonalElevation,
    shadowElevation: Dp = MenuDefaults.ShadowElevation,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tv = LocalAppWindow.current.isTv
    val menuFocus = remember { FocusRequester() }
    // 电视：菜单是独立的 Popup 窗口，打开后里面没有焦点目标，遥控器方向键和确认键落不到菜单项上。
    // 把请求器挂在菜单容器（焦点组）上，打开后落到第一项；和对话框一样要等窗口拿到输入焦点，会被静默拒绝，按帧重试。
    val focusModifier = if (tv) modifier.focusRequester(menuFocus).focusGroup() else modifier
    val focusManager = LocalFocusManager.current
    var wasExpanded by remember { mutableStateOf(false) }
    if (tv) {
        LaunchedEffect(expanded) {
            if (expanded) {
                wasExpanded = true
                // 弹窗拿走输入焦点后主窗口不会自动清掉自己的焦点，背后的触发按钮还会继续画焦点框
                focusManager.clearFocus(force = true)
                menuFocus.requestFocusWithRetry(timeoutMs = 1_000L)
            } else if (wasExpanded) {
                wasExpanded = false
                restoreFocus?.requestFocusWithRetry()
            }
        }
    }
    OutsideTvFocusFill {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            modifier = focusModifier.appTapHaptics(),
            offset = offset,
            scrollState = scrollState,
            properties = properties,
            shape = shape,
            containerColor = containerColor.takeOrElse { MenuDefaults.containerColor },
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            border = border,
            content = content,
        )
    }
}
