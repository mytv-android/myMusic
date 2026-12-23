package com.github.mytv.music.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation

/**
 * 应用统一的文本输入入口。电视聚焦时只浏览，确认键或点击才建立输入会话；
 * 否则系统输入法会先消费方向键，页面收不到离开文本框的按键。手机和平板保留 Material 默认行为。
 */
@Composable
fun AppOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = TextFieldDefaults.colors(),
) {
    if (!LocalAppWindow.current.isTv) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            label = label,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            prefix = prefix,
            suffix = suffix,
            supportingText = supportingText,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            interactionSource = interactionSource,
            shape = shape,
            colors = colors,
        )
        return
    }

    val input = rememberTvTextFieldInput(value, onValueChange)
    OutlinedTextField(
        state = input.state,
        modifier = modifier.then(input.navigationModifier(enabled && !readOnly)),
        enabled = enabled,
        readOnly = readOnly || !input.editing,
        textStyle = textStyle,
        label = label?.let { content -> { content() } },
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        isError = isError,
        outputTransformation = visualTransformation.toOutputTransformation(),
        keyboardOptions = keyboardOptions.copy(showKeyboardOnFocus = input.editing && !readOnly),
        onKeyboardAction = keyboardActions.toStateHandler(keyboardOptions.imeAction),
        lineLimits = textFieldLineLimits(singleLine, minLines, maxLines),
        interactionSource = interactionSource,
        shape = shape,
        colors = colors,
    )
}

/** 保留光标和选区的重载，行为与字符串版一致。 */
@Composable
fun AppOutlinedTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = TextFieldDefaults.colors(),
) {
    if (!LocalAppWindow.current.isTv) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            label = label,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            prefix = prefix,
            suffix = suffix,
            supportingText = supportingText,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            interactionSource = interactionSource,
            shape = shape,
            colors = colors,
        )
        return
    }

    val input = rememberTvTextFieldInput(value, onValueChange)
    OutlinedTextField(
        state = input.state,
        modifier = modifier.then(input.navigationModifier(enabled && !readOnly)),
        enabled = enabled,
        readOnly = readOnly || !input.editing,
        textStyle = textStyle,
        label = label?.let { content -> { content() } },
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        isError = isError,
        outputTransformation = visualTransformation.toOutputTransformation(),
        keyboardOptions = keyboardOptions.copy(showKeyboardOnFocus = input.editing && !readOnly),
        onKeyboardAction = keyboardActions.toStateHandler(keyboardOptions.imeAction),
        lineLimits = textFieldLineLimits(singleLine, minLines, maxLines),
        interactionSource = interactionSource,
        shape = shape,
        colors = colors,
    )
}

/** 与 [AppOutlinedTextField] 共用电视输入行为，供需要自定义装饰框的页面使用。 */
@Composable
fun AppBasicTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = TextStyle.Default,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    interactionSource: MutableInteractionSource? = null,
    cursorBrush: Brush = SolidColor(Color.Black),
    decorationBox: @Composable (innerTextField: @Composable () -> Unit) -> Unit = { it() },
) {
    if (!LocalAppWindow.current.isTv) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            visualTransformation = visualTransformation,
            interactionSource = interactionSource,
            cursorBrush = cursorBrush,
            decorationBox = decorationBox,
        )
        return
    }

    val input = rememberTvTextFieldInput(value, onValueChange)
    BasicTextField(
        state = input.state,
        modifier = modifier.then(input.navigationModifier(enabled && !readOnly)),
        enabled = enabled,
        readOnly = readOnly || !input.editing,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions.copy(showKeyboardOnFocus = input.editing && !readOnly),
        onKeyboardAction = keyboardActions.toStateHandler(keyboardOptions.imeAction),
        lineLimits = textFieldLineLimits(singleLine, minLines, maxLines),
        interactionSource = interactionSource,
        cursorBrush = cursorBrush,
        outputTransformation = visualTransformation.toOutputTransformation(),
        decorator = TextFieldDecorator { innerTextField -> decorationBox(innerTextField) },
    )
}

@Composable
private fun rememberTvTextFieldInput(
    value: String,
    onValueChange: (String) -> Unit,
): TvTextFieldInput {
    val state = rememberTextFieldState(value)
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    var changeVersion by remember(state) { mutableStateOf(0) }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text ->
            if (text != currentValue) {
                currentOnValueChange(text)
                changeVersion++
            }
        }
    }
    LaunchedEffect(state, value, changeVersion) {
        if (value != state.text.toString()) state.edit { replace(0, length, value) }
    }
    return rememberTvTextFieldInput(state)
}

@Composable
private fun rememberTvTextFieldInput(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
): TvTextFieldInput {
    val state = rememberTextFieldState(value.text, value.selection)
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    var changeVersion by remember(state) { mutableStateOf(0) }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() to state.selection }.collect { (text, selection) ->
            if (text != currentValue.text || selection != currentValue.selection) {
                currentOnValueChange(TextFieldValue(text, selection))
                changeVersion++
            }
        }
    }
    LaunchedEffect(state, value, changeVersion) {
        if (value.text != state.text.toString()) {
            state.edit {
                replace(0, length, value.text)
                selection = value.selection
            }
        } else if (value.selection != state.selection) {
            state.edit { selection = value.selection }
        }
    }
    return rememberTvTextFieldInput(state)
}

@Composable
private fun rememberTvTextFieldInput(state: TextFieldState): TvTextFieldInput {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val input = remember(state, keyboard, focus) { TvTextFieldInput(state, keyboard, focus) }
    BackHandler(enabled = input.editing) { input.finishEditing() }
    return input
}

private class TvTextFieldInput(
    val state: TextFieldState,
    private val keyboard: SoftwareKeyboardController?,
    private val focus: FocusManager,
) {
    var editing by mutableStateOf(false)

    fun finishEditing() {
        editing = false
        keyboard?.hide()
    }

    fun navigationModifier(canEdit: Boolean): Modifier = Modifier
        .onFocusChanged { if (!it.hasFocus) editing = false }
        .onPreviewKeyEvent { event ->
            when (event.key) {
                Key.DirectionUp, Key.DirectionDown -> {
                    if (event.type == KeyEventType.KeyDown) {
                        finishEditing()
                        focus.moveFocus(if (event.key == Key.DirectionUp) FocusDirection.Up else FocusDirection.Down)
                    }
                    true
                }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                    if (!canEdit) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        if (editing) keyboard?.show() else editing = true
                    }
                    true
                }
                else -> false
            }
        }
        .pointerInput(canEdit) {
            if (!canEdit) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) editing = true
                }
            }
        }
}

private fun textFieldLineLimits(singleLine: Boolean, minLines: Int, maxLines: Int): TextFieldLineLimits =
    if (singleLine) TextFieldLineLimits.SingleLine
    else TextFieldLineLimits.MultiLine(minHeightInLines = minLines, maxHeightInLines = maxLines)

private fun VisualTransformation.toOutputTransformation(): OutputTransformation? = when (this) {
    VisualTransformation.None -> null
    is PasswordVisualTransformation -> OutputTransformation {
        replace(0, length, mask.toString().repeat(length))
    }
    else -> null
}

private fun KeyboardActions.toStateHandler(actionType: ImeAction): KeyboardActionHandler = KeyboardActionHandler { performDefault ->
    val action = when (actionType) {
        ImeAction.Done -> onDone
        ImeAction.Go -> onGo
        ImeAction.Next -> onNext
        ImeAction.Previous -> onPrevious
        ImeAction.Search -> onSearch
        ImeAction.Send -> onSend
        else -> null
    }
    if (action == null) {
        performDefault()
    } else {
        action(object : KeyboardActionScope {
            override fun defaultKeyboardAction(imeAction: ImeAction) {
                if (imeAction == actionType) performDefault()
            }
        })
    }
}
