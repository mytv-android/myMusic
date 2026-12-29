@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.music.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.material3.IconToggleButtonShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonShapes
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AssistChip as M3AssistChip
import androidx.compose.material3.Button as M3Button
import androidx.compose.material3.DropdownMenuItem as M3DropdownMenuItem
import androidx.compose.material3.FilledIconButton as M3FilledIconButton
import androidx.compose.material3.FilledTonalButton as M3FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton as M3FilledTonalIconButton
import androidx.compose.material3.FilterChip as M3FilterChip
import androidx.compose.material3.IconButton as M3IconButton
import androidx.compose.material3.IconToggleButton as M3IconToggleButton
import androidx.compose.material3.OutlinedButton as M3OutlinedButton
import androidx.compose.material3.Surface as M3Surface
import androidx.compose.material3.TextButton as M3TextButton
import androidx.compose.material3.ToggleButton as M3ToggleButton

// Material3 的按钮、标签、菜单项，和原版同名同参，只多一件事：电视上焦点落上来时整块反色（TvFocusFill）。
// 手机上原样转给 Material3。界面代码一律用这里的，不要直接引 androidx.compose.material3 的同名组件，
// 否则电视上那个按钮就只剩描边（FocusButtonImportsTest 会拦下来）。

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3Button(
            onClick, modifier.then(fill.observe), enabled, shape, colors.on(fill, base),
            border = border.takeUnless { fill.focused }, contentPadding = contentPadding, interactionSource = interactionSource, content = content,
        )
    }
}

/** 按下时圆角收小的按钮。 */
@Composable
fun Button(
    onClick: () -> Unit,
    shapes: ButtonShapes,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight),
    content: @Composable RowScope.() -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3Button(
            onClick, shapes, modifier.then(fill.observe), enabled, colors.on(fill, base),
            contentPadding = contentPadding, content = content,
        )
    }
}

@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.filledTonalShape,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3FilledTonalButton(
            onClick, modifier.then(fill.observe), enabled, shape, colors.on(fill, base),
            border = border.takeUnless { fill.focused }, contentPadding = contentPadding, interactionSource = interactionSource, content = content,
        )
    }
}

/** 按下时圆角收小的按钮。 */
@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    shapes: ButtonShapes,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight),
    content: @Composable RowScope.() -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3FilledTonalButton(
            onClick, shapes, modifier.then(fill.observe), enabled, colors.on(fill, base),
            contentPadding = contentPadding, content = content,
        )
    }
}

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3OutlinedButton(
            onClick, modifier.then(fill.observe), enabled, shape, colors.on(fill, base),
            border = border.takeUnless { fill.focused }, contentPadding = contentPadding, interactionSource = interactionSource, content = content,
        )
    }
}

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3TextButton(
            onClick, modifier.then(fill.observe), enabled, shape, colors.on(fill, base),
            border = border.takeUnless { fill.focused }, contentPadding = contentPadding, interactionSource = interactionSource, content = content,
        )
    }
}

@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = IconButtonDefaults.standardShape,
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3IconButton(onClick, modifier.then(fill.observe), enabled, colors.on(fill, base), interactionSource, shape, content)
    }
}

/** 按下时变形的图标按钮。 */
@Composable
fun IconButton(
    onClick: () -> Unit,
    shapes: IconButtonShapes,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3IconButton(onClick, shapes, modifier.then(fill.observe), enabled, colors.on(fill, base), interactionSource, content)
    }
}

@Composable
fun FilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = IconButtonDefaults.filledShape,
    colors: IconButtonColors = IconButtonDefaults.filledIconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3FilledIconButton(onClick, modifier.then(fill.observe), enabled, shape, colors.on(fill, base), interactionSource, content)
    }
}

@Composable
fun FilledTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = IconButtonDefaults.filledShape,
    colors: IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3FilledTonalIconButton(onClick, modifier.then(fill.observe), enabled, shape, colors.on(fill, base), interactionSource, content)
    }
}

@Composable
fun IconToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconToggleButtonColors = IconButtonDefaults.iconToggleButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = IconButtonDefaults.standardShape,
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3IconToggleButton(checked, onCheckedChange, modifier.then(fill.observe), enabled, colors.on(fill, base), interactionSource, shape, content)
    }
}

/** 选中、按下时变形的图标开关。 */
@Composable
fun IconToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shapes: IconToggleButtonShapes,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconToggleButtonColors = IconButtonDefaults.iconToggleButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        M3IconToggleButton(checked, onCheckedChange, shapes, modifier.then(fill.observe), enabled, colors.on(fill, base), interactionSource, content)
    }
}

/** 选中的那个焦点落上来时用带主题色的浅底，和没选中的（中性浅灰）分得开。 */
@Composable
fun ToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shapes: ToggleButtonShapes = ToggleButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
    contentPadding: PaddingValues = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight),
    content: @Composable RowScope.() -> Unit,
) = TvFocusFill { fill ->
    val scheme = MaterialTheme.colorScheme
    M3ToggleButton(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.then(fill.observe),
        enabled = enabled,
        shapes = shapes,
        colors = if (fill.focused) {
            ToggleButtonDefaults.toggleButtonColors(
                containerColor = scheme.surface,
                contentColor = scheme.onSurface,
                checkedContainerColor = scheme.primaryContainer,
                checkedContentColor = scheme.onPrimaryContainer,
            )
        } else {
            ToggleButtonDefaults.toggleButtonColors()
        },
        contentPadding = contentPadding,
        content = content,
    )
}

@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
) = TvFocusFill { fill ->
    val scheme = MaterialTheme.colorScheme
    M3FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier.then(fill.observe),
        enabled = enabled,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        colors = if (fill.focused) {
            FilterChipDefaults.filterChipColors(
                containerColor = scheme.surface,
                labelColor = scheme.onSurface,
                iconColor = scheme.onSurface,
                selectedContainerColor = scheme.primaryContainer,
                selectedLabelColor = scheme.onPrimaryContainer,
                selectedLeadingIconColor = scheme.onPrimaryContainer,
                selectedTrailingIconColor = scheme.onPrimaryContainer,
            )
        } else {
            FilterChipDefaults.filterChipColors()
        },
        border = if (fill.focused) null else FilterChipDefaults.filterChipBorder(enabled, selected),
    )
}

@Composable
fun AssistChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = AssistChipDefaults.shape,
) = TvFocusFill { fill ->
    val scheme = MaterialTheme.colorScheme
    M3AssistChip(
        onClick = onClick,
        label = label,
        modifier = modifier.then(fill.observe),
        enabled = enabled,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        colors = if (fill.focused) {
            AssistChipDefaults.assistChipColors(
                containerColor = scheme.surface,
                labelColor = scheme.onSurface,
                leadingIconContentColor = scheme.onSurface,
                trailingIconContentColor = scheme.onSurface,
            )
        } else {
            AssistChipDefaults.assistChipColors()
        },
        border = if (fill.focused) null else AssistChipDefaults.assistChipBorder(enabled),
    )
}

/** 菜单项：电视上左右缩进一点，焦点底色是一块圆角的浅灰，不贴着菜单边。 */
@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuItemContentPadding,
) {
    val tv = LocalAppWindow.current.isTv
    TvFocusFill { fill ->
        M3DropdownMenuItem(
            text = text,
            onClick = onClick,
            modifier = if (tv) modifier.padding(horizontal = 8.dp).clip(MenuItemFocusShape).then(fill.paint) else modifier,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            enabled = enabled,
            colors = MenuDefaults.itemColors(),
            contentPadding = contentPadding,
        )
    }
}

private val MenuItemFocusShape = RoundedCornerShape(12.dp)

@Composable
fun SplitLeadingButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shapes: SplitButtonShapes = SplitButtonDefaults.leadingButtonShapesFor(SplitButtonDefaults.SmallContainerHeight),
    content: @Composable RowScope.() -> Unit,
) {
    val base = MaterialTheme.colorScheme
    val colors = ButtonDefaults.buttonColors()
    TvFocusFill { fill ->
        SplitButtonDefaults.LeadingButton(
            onClick = onClick,
            modifier = modifier.then(fill.observe),
            shapes = shapes,
            colors = colors.on(fill, base),
            content = content,
        )
    }
}

@Composable
fun SplitTrailingButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    shapes: SplitButtonShapes = SplitButtonDefaults.trailingButtonShapesFor(SplitButtonDefaults.SmallContainerHeight),
    content: @Composable RowScope.() -> Unit,
) {
    val base = MaterialTheme.colorScheme
    val colors = ButtonDefaults.buttonColors()
    TvFocusFill { fill ->
        SplitButtonDefaults.TrailingButton(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier.then(fill.observe),
            shapes = shapes,
            colors = colors.on(fill, base),
            content = content,
        )
    }
}

/**
 * 能按的 Surface（圆钮、磁贴、胶囊）。里面的文字和图标不要写死 [contentColor]，用默认的 LocalContentColor，
 * 焦点落上来时才会跟着变成深色。
 */
@Composable
fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RectangleShape,
    color: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = contentColorFor(color),
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    TvFocusFill { fill ->
        val scheme = MaterialTheme.colorScheme
        M3Surface(
            onClick = onClick,
            modifier = modifier.then(fill.observe),
            enabled = enabled,
            shape = shape,
            color = if (fill.focused) scheme.surface else color,
            contentColor = if (fill.focused) scheme.contentOnFill(base, contentColor) else contentColor,
            shadowElevation = shadowElevation,
            border = border.takeUnless { fill.focused },
            interactionSource = interactionSource,
            content = content,
        )
    }
}

/** 焦点底色上的内容色：图标原来染主色（开着）、错误色（录音中、删除）的保留这层意思，其余用正文色。 */
private fun ColorScheme.contentOnFill(base: ColorScheme, content: Color): Color = when (content) {
    base.primary -> primary
    base.error -> error
    else -> onSurface
}

@Composable
private fun ButtonColors.on(fill: TvFill, base: ColorScheme): ButtonColors {
    if (!fill.focused) return this
    val scheme = MaterialTheme.colorScheme
    // 文字按钮默认就是主色，不算“开着”，只留错误色
    val danger = contentColor == base.error || containerColor == base.error
    return copy(containerColor = scheme.surface, contentColor = if (danger) scheme.error else scheme.onSurface)
}

@Composable
private fun IconButtonColors.on(fill: TvFill, base: ColorScheme): IconButtonColors {
    if (!fill.focused) return this
    val scheme = MaterialTheme.colorScheme
    return copy(containerColor = scheme.surface, contentColor = scheme.contentOnFill(base, contentColor))
}

@Composable
private fun IconToggleButtonColors.on(fill: TvFill, base: ColorScheme): IconToggleButtonColors {
    if (!fill.focused) return this
    val scheme = MaterialTheme.colorScheme
    return copy(
        containerColor = scheme.surface,
        contentColor = scheme.onSurface,
        checkedContainerColor = scheme.surface,
        checkedContentColor = scheme.contentOnFill(base, checkedContentColor),
    )
}
