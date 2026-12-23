package com.github.mytv.music.ui.harness

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.stats.formatListenDuration
import com.github.mytv.music.harness.HarnessAgent
import com.github.mytv.music.harness.HarnessAttachmentMeta
import com.github.mytv.music.harness.HarnessAudioRecorder
import com.github.mytv.music.harness.HarnessChatMessage
import com.github.mytv.music.harness.HarnessContext
import com.github.mytv.music.harness.HarnessDraftPlaylist
import com.github.mytv.music.harness.HarnessRecommendation
import com.github.mytv.music.harness.HarnessMedia
import com.github.mytv.music.harness.HarnessPermissionRequest
import com.github.mytv.music.harness.HarnessProposal
import com.github.mytv.music.harness.HarnessProposalItem
import com.github.mytv.music.harness.HarnessRuntime
import com.github.mytv.music.harness.HarnessSpeechRecognizer
import com.github.mytv.music.harness.HarnessToolResult
import com.github.mytv.music.harness.HarnessTraceStep
import com.github.mytv.music.harness.HarnessUiState
import com.github.mytv.music.harness.HarnessWire
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.MusicChip
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.IconTone
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalOverlayPadding
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.ToneIcon
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.InfoNote
import com.github.mytv.music.ui.adaptive.FoldRow
import com.github.mytv.music.ui.relativeTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** 从组合里拿进程级的 myHarness 运行时（首次取在主线程创建）。 */
@Composable
fun rememberHarnessRuntime(): HarnessRuntime {
    val context = LocalContext.current
    return remember(context) { (context.applicationContext as MyMusicApp).harness }
}

internal fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@Composable
private fun Modifier.readableFocus(shape: Shape = RoundedCornerShape(20.dp)): Modifier {
    val tv = LocalAppWindow.current.isTv
    val ring = tvFocusRing(shape)
    return if (tv) this.then(ring).focusable() else this
}

private val Prompts = listOf(
    "为什么这首歌播不了？" to "查一下当前播放为什么失败，需要的话给出恢复提议",
    "找些适合雨夜听的歌" to "找一些适合雨夜听的中文慢歌",
    "总结我这周的收听" to "总结一下我这周的听歌情况",
    "把答案藏进设置" to "帮我看看哪些设置能让听歌更省流量",
)

@Composable
fun HarnessScreen(app: AppNav, onOpenModels: () -> Unit, onOpenPermissions: () -> Unit) {
    val host = LocalContext.current.applicationContext as MyMusicApp
    val runtime = rememberHarnessRuntime()
    val state by runtime.state.collectAsState()
    val window = LocalAppWindow.current
    val gutter = window.gutter
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    var sessionsOpen by remember { mutableStateOf(false) }
    var voiceOpen by remember { mutableStateOf(false) }

    // edge-to-edge 下默认的 adjustPan 会把整个窗口（包括标题）顶进状态栏；
    // 在 myHarness 页改用 adjustResize，再把 IME 高度只加到底部输入区
    DisposableEffect(activity, window.isTv) {
        val w = activity?.window
        val previous = w?.attributes?.softInputMode
        if (!window.isTv && w != null) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        onDispose {
            if (!window.isTv && w != null && previous != null) w.setSoftInputMode(previous)
        }
    }
    val density = LocalDensity.current
    val imeBottom = with(density) { WindowInsets.ime.getBottom(this).toDp() }
    val keyboardOpen = imeBottom > 0.dp

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) { HarnessMedia.decodeImage(context, uri) }
                if (bytes != null) runtime.addImageAttachment(bytes, "image/jpeg", "USER_PICKED", "图片")
                else runtime.showNotice("这张图片读不出来，请换一张试试")
            }
        }
    }
    val onPickImage: () -> Unit = { imagePicker.launch("image/*") }
    val onScreenshot: () -> Unit = {
        val bytes = activity?.window?.decorView?.let { HarnessMedia.captureView(it) }
        if (bytes != null) runtime.addImageAttachment(bytes, "image/png", "APP_SCREENSHOT", "应用截图")
        else runtime.showNotice("截图失败：请停留在 myHarness 页面再试")
    }
    val onOpenVoice: () -> Unit = { voiceOpen = true }

    val subtitle = when {
        state.activeConfig == null -> "选择聊天模型后即可开始"
        !state.connected -> "请先测试聊天模型的连接"
        state.busy || state.applying -> "正在处理…"
        else -> {
            val cfg = state.activeConfig?.title.orEmpty()
            val agent = if (state.agentMode == "auto") "自动选择 Agent" else HarnessAgent.byId(state.agentMode)?.label ?: "总控助手"
            "$cfg · $agent"
        }
    }

    PageScaffold(
        title = "myHarness",
        subtitle = subtitle,
        onBack = app::back,
        actions = {
            IconButton(onClick = onOpenModels, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.SmartToy, "接入模型")
            }
            IconButton(onClick = onOpenPermissions, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.Shield, "权限与数据")
            }
            IconButton(onClick = { sessionsOpen = true }, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.History, "会话")
            }
            IconButton(onClick = runtime::newSession, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.AddComment, "新对话")
            }
        },
    ) { padding ->
        val overlayBottom = LocalOverlayPadding.current.calculateBottomPadding()
        val twoPaneComposerBottom = if (keyboardOpen) {
            (imeBottom + 8.dp).coerceAtLeast(8.dp)
        } else {
            (overlayBottom - 12.dp).coerceAtLeast(8.dp)
        }
        val singleComposerBottom = if (keyboardOpen) {
            (imeBottom + 8.dp).coerceAtLeast(8.dp)
        } else {
            (padding.calculateBottomPadding() - 16.dp).coerceAtLeast(8.dp)
        }
        // 小屏电视启用侧栏后，固定 420dp 的聊天栏会把右侧会话信息挤成单字列。
        if (window.twoPane && (!window.isTv || window.widthDp >= 840)) {
            FoldRow(
                startWidth = 420.dp,
                modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
                start = {
                    HarnessConversation(
                        runtime = runtime,
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = gutter, end = gutter, top = 8.dp, bottom = 8.dp),
                        composerBottom = twoPaneComposerBottom,
                        imeOpen = keyboardOpen,
                        onOpenModels = onOpenModels,
                        onPickImage = onPickImage,
                        onScreenshot = onScreenshot,
                        onOpenVoice = onOpenVoice,
                        onQuickPrompt = { text, prompt -> runtime.setDraft(text); runtime.send(prompt) },
                    )
                },
                end = {
                    HarnessSidePane(runtime, state, Modifier.fillMaxSize(), gutter, overlayBottom)
                },
            )
        } else {
            HarnessConversation(
                runtime = runtime,
                state = state,
                modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
                contentPadding = PaddingValues(start = gutter, end = gutter, top = 8.dp, bottom = 8.dp),
                composerBottom = singleComposerBottom,
                imeOpen = keyboardOpen,
                onOpenModels = onOpenModels,
                onPickImage = onPickImage,
                onScreenshot = onScreenshot,
                onOpenVoice = onOpenVoice,
                onQuickPrompt = { text, prompt -> runtime.setDraft(text); runtime.send(prompt) },
            )
        }
    }

    state.pendingPermission?.let { request ->
        HarnessPermissionDialog(request, window.isTv, runtime)
    }

    if (sessionsOpen) {
        HarnessSessionsSheet(state, runtime, onDismiss = { sessionsOpen = false })
    }
    if (voiceOpen) {
        HarnessVoiceSheet(
            runtime = runtime,
            state = state,
            activity = activity,
            onDismiss = { voiceOpen = false },
        )
    }
}

// ---------------- 对话列 ----------------

@Composable
private fun HarnessConversation(
    runtime: HarnessRuntime,
    state: HarnessUiState,
    modifier: Modifier,
    contentPadding: PaddingValues,
    composerBottom: Dp,
    imeOpen: Boolean,
    onOpenModels: () -> Unit,
    onPickImage: () -> Unit,
    onScreenshot: () -> Unit,
    onOpenVoice: () -> Unit,
    onQuickPrompt: (String, String) -> Unit,
) {
    val window = LocalAppWindow.current
    val gutter = window.gutter
    val listState = rememberLazyListState()
    val messages = state.session.messages
    val resultFocus = remember { FocusRequester() }
    LaunchedEffect(messages.size, state.busy, imeOpen, state.recommendation) {
        if (messages.isEmpty() && !state.busy) {
            runCatching { listState.scrollToItem(0) }
            return@LaunchedEffect
        }
        if (imeOpen && messages.isEmpty()) return@LaunchedEffect
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) runCatching { listState.animateScrollToItem(count - 1) }
        // 换一张或加入后原按钮可能消失，等列表滚到卡片再把遥控焦点交给结果文字。
        if (window.isTv && !state.busy && !imeOpen && state.recommendation?.busy == false) {
            resultFocus.requestFocusWithRetry(maxFrames = 8)
        }
    }
    Column(modifier) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!state.connected) {
                item(key = "connect", contentType = "card") { HarnessConnectCard(state, onOpenModels) }
            }
            item(key = "agents", contentType = "row") { HarnessAgentRow(state, runtime) }
            state.context?.let { ctx ->
                item(key = "context", contentType = "row") { HarnessContextBar(ctx, runtime::clearContext) }
            }
            if (messages.isEmpty() && !state.busy) {
                item(key = "prompts", contentType = "row") {
                    HarnessPromptChips(state, onQuickPrompt)
                }
            }
            itemsIndexed(messages, key = { _, m -> m.id }, contentType = { _, m -> m.role }) { _, message ->
                HarnessMessageBlock(message, state, runtime)
            }
            if (state.busy) {
                item(key = "running", contentType = "running") {
                    HarnessRunningBlock(state)
                }
            }
            state.recommendation?.let { card ->
                item(key = "recommend:${card.id}", contentType = "recommendation") {
                    HarnessRecommendationCard(card, runtime, resultFocus, !state.busy && !state.applying && !card.busy)
                }
            }
            if (state.error.isNotBlank() || state.notice.isNotBlank()) {
                item(key = "notice", contentType = "notice") {
                    HarnessNotice(state.error.ifBlank { state.notice }, state.error.isNotBlank(), runtime::dismissNotice)
                }
            }
        }
        HarnessComposer(
            state = state,
            runtime = runtime,
            onPickImage = onPickImage,
            onScreenshot = onScreenshot,
            onOpenVoice = onOpenVoice,
            bottomPadding = composerBottom,
            horizontalPadding = gutter,
        )
    }
}

@Composable
private fun HarnessConnectCard(state: HarnessUiState, onOpenModels: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (state.configs.isEmpty()) "先接入你的模型" else "选择聊天模型", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(
                when {
                    state.configs.isEmpty() -> "填写模型连接信息，测试并保存后选为聊天模型。"
                    state.activeConfig == null -> "可以使用已保存的模型。选择聊天模型不会改变歌单分类设置。"
                    else -> "当前聊天模型还没有通过连接测试，请打开模型管理重新测试并保存。"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Button(onClick = onOpenModels, modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp))) {
                Text(if (state.configs.isEmpty()) "接入我的模型" else "模型管理")
            }
        }
    }
}

@Composable
private fun HarnessAgentRow(state: HarnessUiState, runtime: HarnessRuntime) {
    val agents = listOf("auto" to "自动") + HarnessAgent.entries.filter { it != HarnessAgent.HARNESS }.map { it.agentId to it.label }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            agents.forEach { (id, label) ->
                MusicChip(
                    text = label,
                    selected = state.agentMode == id,
                    description = if (id == "auto") "由模型每轮自动选择专业 Agent" else "锁定为$label",
                    onClick = { if (!state.busy) runtime.selectAgent(id) },
                )
            }
        }
        if (state.activeAgent.isNotBlank()) {
            val label = HarnessAgent.byId(state.activeAgent)?.label ?: state.activeAgent
            Text("模型已选：$label", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        } else if (state.busy && state.agentMode != "auto") {
            val label = HarnessAgent.byId(state.agentMode)?.label ?: "总控助手"
            Text("当前 Agent：$label", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HarnessContextBar(ctx: HarnessContext, onClear: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when (ctx.source) {
                        "player" -> "来自播放页"
                        "collection" -> "来自当前歌单 / 专辑"
                        else -> "当前上下文"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    listOf(ctx.title.ifBlank { "当前播放" }, ctx.subtitle).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onClear, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "移除上下文") }
        }
    }
}

@Composable
private fun HarnessPromptChips(state: HarnessUiState, onPick: (String, String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("可以试试", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Prompts.forEach { (label, prompt) ->
            Surface(
                onClick = { onPick(label, prompt) },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().readableFocus(RoundedCornerShape(16.dp)),
            ) {
                Text(label, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun HarnessMessageBlock(message: HarnessChatMessage, state: HarnessUiState, runtime: HarnessRuntime) {
    when (message.role) {
        "user" -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.widthIn(max = 340.dp),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (message.attachments.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                message.attachments.forEach { meta ->
                                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)) {
                                        Text(
                                            meta.label.ifBlank { if (meta.kind == "AUDIO") "录音" else "图片" },
                                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            }
                        }
                        if (message.text.isNotBlank()) {
                            Text(message.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
            }
        }
        "assistant" -> {
            if (message.text.isBlank() && message.trace.isEmpty()) return
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToneIcon(Icons.Filled.AutoAwesome, IconTone.Primary, size = 28.dp)
                    val agent = HarnessAgent.byId(message.agent)?.takeIf { it != HarnessAgent.HARNESS }
                    Text(agent?.label ?: "myHarness", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (message.interrupted) {
                        Text("未完成", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (message.text.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.widthIn(max = 560.dp),
                    ) {
                        HarnessMarkdown(
                            message.text,
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
                if (message.trace.isNotEmpty()) HarnessTraceList(message.trace)
            }
        }
        "tool" -> {
            message.toolResults.forEach { result ->
                HarnessToolResultBlock(result, state, runtime)
            }
        }
    }
}

@Composable
private fun HarnessRunningBlock(state: HarnessUiState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.trace.isNotEmpty()) HarnessTraceList(state.trace)
        if (state.streamingText.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                HarnessMarkdown(
                    state.streamingText,
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text("正在思考…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HarnessNotice(text: String, isError: Boolean, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.weight(1f)) {
            InfoNote(text, tone = if (isError) "red" else "neutral")
        }
        IconButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "关闭提示") }
    }
}

@Composable
private fun HarnessTraceList(trace: List<HarnessTraceStep>) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.readableFocus(RoundedCornerShape(16.dp))) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            trace.forEach { step ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                        when (step.state) {
                            "running" -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                            "error" -> Icon(Icons.Filled.ErrorOutline, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                            "locked" -> Icon(Icons.Filled.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(step.label, Modifier.width(76.dp), style = MaterialTheme.typography.labelLarge)
                    Text(
                        step.value,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (step.state == "error") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ---------------- 工具结果卡片 ----------------

private fun payloadObject(raw: String): JsonObject? =
    runCatching { HarnessWire.json.parseToJsonElement(raw).jsonObject }.getOrNull()

@Composable
private fun HarnessToolResultBlock(result: HarnessToolResult, state: HarnessUiState, runtime: HarnessRuntime) {
    when (result.ui) {
        "proposal" -> {
            val proposal = state.proposals.firstOrNull { it.id == result.uiPayload }
            if (proposal != null) {
                HarnessProposalCard(proposal, state, runtime)
            } else {
                HarnessCompactCard(result.uiTitle.ifBlank { "提议" }, "这项提议已处理或已过期；需要时请重新生成。")
            }
        }
        "evidence" -> {
            val payload = payloadObject(result.uiPayload)
            if (payload != null) HarnessEvidenceCard(payload, result.uiTitle) else HarnessCompactCard(result.uiTitle, "已读取")
        }
        "tracks" -> {
            val payload = payloadObject(result.uiPayload)
            if (payload != null) HarnessTracksCard(payload, result.uiTitle) else HarnessCompactCard(result.uiTitle, "已读取歌曲")
        }
        "draft_playlist" -> {
            val draft = state.session.draftPlaylists.firstOrNull { it.id == result.uiPayload }
            if (draft != null) HarnessDraftPlaylistCard(draft, state, runtime)
            else HarnessCompactCard(result.uiTitle.ifBlank { "临时歌单" }, "这个临时歌单已删除")
        }
        "stats" -> {
            val payload = payloadObject(result.uiPayload)
            if (payload != null) HarnessStatsCard(payload) else HarnessCompactCard(result.uiTitle, "已读取统计")
        }
        "routes" -> {
            val payload = payloadObject(result.uiPayload)
            if (payload != null) HarnessRoutesCard(payload, result.uiTitle) else HarnessCompactCard(result.uiTitle, "已读取")
        }
        "route" -> {
            val routeId = payloadObject(result.uiPayload)?.get("route_id")?.jsonPrimitive?.contentOrNull.orEmpty()
            if (routeId.isNotBlank()) HarnessCompactCard("正在打开页面", routeId) else Unit
        }
        "agent" -> Unit
        "playback" -> {
            val payload = payloadObject(result.uiPayload)
            val title = payload?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
            val playing = payload?.get("playing")?.jsonPrimitive?.contentOrNull
            val action = payload?.get("action")?.jsonPrimitive?.contentOrNull
            HarnessCompactCard(
                result.uiTitle.ifBlank { "播放控制" },
                listOfNotNull(
                    action?.let { "动作：$it" },
                    playing?.let { "当前状态：${if (it == "true") "正在播放" else "已暂停"}" },
                    title.takeIf { it.isNotBlank() }?.let { "歌曲：$it" },
                ).joinToString(" · ").ifBlank { "已执行并读回状态" },
            )
        }
        "ping" -> HarnessCompactCard(result.uiTitle.ifBlank { "工具通道正常" }, "连接测试工具已返回")
        "settings" -> HarnessCompactCard(result.uiTitle.ifBlank { "设置信息" }, "只读设置信息已交给模型，界面不展开")
        "error" -> {
            val msg = payloadObject(result.uiPayload)?.get("message")?.jsonPrimitive?.contentOrNull
                ?: result.uiTitle
            HarnessErrorCard(result.name, msg.ifBlank { "工具未执行" })
        }
        else -> if (!result.ok) HarnessErrorCard(result.name, result.uiTitle.ifBlank { "工具未执行" })
    }
}

@Composable
private fun HarnessCompactCard(title: String, text: String) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.readableFocus(RoundedCornerShape(16.dp))) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HarnessErrorCard(toolName: String, message: String) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.readableFocus(RoundedCornerShape(16.dp))) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Column {
                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                if (toolName.isNotBlank()) Text(toolName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
private fun HarnessEvidenceCard(payload: JsonObject, fallbackTitle: String) {
    val title = payload["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { fallbackTitle.ifBlank { "结果" } }
    val rows = (payload["rows"] as? JsonArray).orEmpty()
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.widthIn(max = 560.dp).readableFocus(RoundedCornerShape(18.dp))) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            rows.forEach { el ->
                val row = el as? JsonObject ?: return@forEach
                val label = row["label"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val value = row["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val state = row["state"]?.jsonPrimitive?.contentOrNull.orEmpty()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    Text(
                        label,
                        Modifier.width(84.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        value,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = when (state) {
                            "warn" -> MaterialTheme.colorScheme.tertiary
                            "locked" -> MaterialTheme.colorScheme.onSurfaceVariant
                            "error" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun HarnessTracksCard(payload: JsonObject, fallbackTitle: String) {
    val title = payload["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { fallbackTitle.ifBlank { "歌曲" } }
    val tracks = (payload["tracks"] as? JsonArray).orEmpty()
    val note = payload["note"]?.jsonPrimitive?.contentOrNull.orEmpty()
        .ifBlank { "候选结果仅供助手筛选，不会自动播放" }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.widthIn(max = 560.dp).readableFocus(RoundedCornerShape(18.dp))) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("$title（${tracks.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            tracks.take(30).forEachIndexed { index, el ->
                val t = el as? JsonObject ?: return@forEachIndexed
                val name = t["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val artist = t["artist"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val source = t["source"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val cover = t["cover"]?.jsonPrimitive?.contentOrNull.orEmpty()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${index + 1}", Modifier.width(22.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (cover.isNotBlank()) Cover(cover, name, 36.dp, corner = 10.dp) else ToneIcon(Icons.Filled.AutoAwesome, IconTone.Secondary, 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(artist, source).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (tracks.isEmpty()) Text("没有找到结果", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HarnessDraftPlaylistCard(draft: HarnessDraftPlaylist, state: HarnessUiState, runtime: HarnessRuntime) {
    val window = LocalAppWindow.current
    val editable = !state.busy && !state.applying
    var saveOpen by rememberSaveable(draft.id) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.widthIn(max = 560.dp).readableFocus(RoundedCornerShape(20.dp)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${draft.title}（${draft.tracks.size}）",
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(
                    onClick = { runtime.deleteDraftPlaylist(draft.id) },
                    enabled = editable,
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Icon(Icons.Filled.Delete, "删除临时歌单") }
            }
            if (draft.note.isNotBlank()) {
                Text(draft.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (draft.savedPlaylistName.isNotBlank()) {
                Text(
                    "已保存为歌单「${draft.savedPlaylistName}」",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (draft.tracks.isEmpty()) {
                Text("临时歌单是空的，可以删除后让助手重新生成", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = if (window.isTv) 420.dp else 320.dp),
                    state = rememberLazyListState(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(draft.tracks, key = { index, item -> "$index:${item.song.key}" }) { index, item ->
                        val song = item.song
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("${index + 1}", Modifier.width(22.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (song.cover.isNotBlank()) Cover(song.cover, song.title, 36.dp, corner = 10.dp)
                            else ToneIcon(Icons.Filled.AutoAwesome, IconTone.Secondary, 36.dp)
                            Column(Modifier.weight(1f)) {
                                Text(song.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOf(song.displayArtist, song.source).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { runtime.removeDraftTrack(draft.id, song.key) },
                                enabled = editable,
                                modifier = Modifier.tvFocusRing(CircleShape),
                            ) { Icon(Icons.Filled.Close, "从临时歌单移除 ${song.title}") }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { runtime.playDraftPlaylist(draft.id) },
                    enabled = editable && draft.tracks.isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                ) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("播放此列表")
                }
                OutlinedButton(
                    onClick = { saveOpen = true },
                    enabled = editable && draft.tracks.isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                ) {
                    Icon(Icons.Filled.Save, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("保存为歌单")
                }
            }
        }
    }
    if (saveOpen) {
        HarnessSaveDraftDialog(draft, state, runtime, onDismiss = { saveOpen = false })
    }
}

@Composable
private fun HarnessSaveDraftDialog(
    draft: HarnessDraftPlaylist,
    state: HarnessUiState,
    runtime: HarnessRuntime,
    onDismiss: () -> Unit,
) {
    val tv = LocalAppWindow.current.isTv
    var name by rememberSaveable(draft.id) { mutableStateOf(draft.title) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(draft.id, tv) {
        if (tv) focus.requestFocusWithRetry()
    }
    fun save() {
        if (name.isNotBlank() && !state.busyOrApplying) {
            runtime.saveDraftPlaylist(draft.id, name)
            onDismiss()
        }
    }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("保存为歌单") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("将 ${draft.tracks.size} 首保存为本地歌单，之后仍可播放这份临时列表。")
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text("歌单名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).tvFieldFocusExit().tvFocusRing(RoundedCornerShape(20.dp)),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }, enabled = name.isNotBlank() && !state.busyOrApplying, modifier = Modifier.tvFocusRing(CircleShape)) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
        },
    )
}

@Composable
private fun HarnessStatsCard(payload: JsonObject) {
    val kind = payload["kind"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val title = payload["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "听歌统计" }
    if (kind == "empty") {
        HarnessCompactCard(title, payload["note"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "这个区间还没有听歌记录" })
        return
    }
    val period = payload["period"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val totalMs = payload["total_ms"]?.jsonPrimitive?.longOrNull ?: 0L
    val plays = payload["plays"]?.jsonPrimitive?.intOrNull ?: 0
    val songs = payload["songs"]?.jsonPrimitive?.intOrNull ?: 0
    val activeDays = payload["active_days"]?.jsonPrimitive?.intOrNull ?: 0
    val days = (payload["days"] as? JsonArray).orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        Triple(
            o["weekday"]?.jsonPrimitive?.intOrNull ?: 0,
            o["played_ms"]?.jsonPrimitive?.longOrNull ?: 0L,
            o["date"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }
    val artists = (payload["top_artists"] as? JsonArray).orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        (o["name"]?.jsonPrimitive?.contentOrNull.orEmpty()) to (o["played_ms"]?.jsonPrimitive?.longOrNull ?: 0L)
    }
    val maxDay = days.maxOfOrNull { it.second } ?: 0L
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.widthIn(max = 560.dp).readableFocus(RoundedCornerShape(20.dp))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Column {
                if (period.isNotBlank()) Text(period, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    formatListenDuration(totalMs),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "$plays 次播放 · $songs 首歌 · $activeDays 天有播放",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (days.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().height(92.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    days.takeLast(14).forEach { (weekday, playedMs, date) ->
                        val fraction = if (maxDay > 0 && playedMs > 0) (playedMs.toFloat() / maxDay).coerceIn(0.06f, 1f) else 0f
                        Column(
                            Modifier.weight(1f).fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Box(
                                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 2.dp),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(0.62f)
                                        .fillMaxHeight(if (fraction > 0f) fraction else 0.04f)
                                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                        .background(if (fraction > 0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
                                )
                            }
                            Text(
                                when (weekday) {
                                    1 -> "一"; 2 -> "二"; 3 -> "三"; 4 -> "四"; 5 -> "五"; 6 -> "六"; 7 -> "日"; else -> ""
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (artists.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("常听歌手", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    artists.take(5).forEachIndexed { index, (name, ms) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${index + 1}. $name", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatListenDuration(ms), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HarnessRoutesCard(payload: JsonObject, fallbackTitle: String) {
    val routes = (payload["routes"] as? JsonArray).orEmpty()
    val charts = (payload["charts"] as? JsonArray).orEmpty()
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.readableFocus(RoundedCornerShape(18.dp))) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(fallbackTitle.ifBlank { "可用的页面" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            routes.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val name = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val desc = o["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                Text(listOf(name, desc).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            charts.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val source = o["source"]?.jsonPrimitive?.contentOrNull.orEmpty()
                Text(listOf(name, source).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun HarnessProposalCard(proposal: HarnessProposal, state: HarnessUiState, runtime: HarnessRuntime) {
    val pending = proposal.items.all { it.status == "pending" }
    val applied = proposal.items.count { it.status == "applied" }
    val skipped = proposal.items.count { it.status == "skipped" }
    val failed = proposal.items.count { it.status == "failed" }
    val expired = pending && System.currentTimeMillis() > proposal.expiresAt
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.widthIn(max = 560.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(proposal.title, Modifier.readableFocus().semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (proposal.summary.isNotBlank()) {
                Text(proposal.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                proposal.items.forEach { item -> HarnessProposalItemRow(item) }
            }
            when {
                !pending -> {
                    val message = when {
                        applied == proposal.items.size && proposal.kind == "UNDO" -> "已撤销 $applied 项设置"
                        applied == 1 && proposal.kind == "FAVORITE" ->
                            if (proposal.items.singleOrNull()?.newRaw == "remove") "已取消收藏" else "已收藏"
                        skipped > 0 && proposal.kind == "FAVORITE" -> "未更改收藏，请重新确认歌曲和收藏状态"
                        applied == proposal.items.size -> "已应用 $applied 项"
                        applied > 0 -> "已应用 $applied 项，跳过 $skipped 项" + if (failed > 0) "，失败 $failed 项" else ""
                        skipped > 0 -> "设置状态已变化，未应用；请重新生成"
                        else -> "未应用（失败 $failed 项）"
                    }
                    Text(
                        message,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (applied > 0) MaterialTheme.colorScheme.primary else if (failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                expired -> Text("提议已过期（10 分钟内有效），请让助手重新生成", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { runtime.dismissProposal(proposal.id) },
                            enabled = !state.applying && !state.busy,
                            modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(CircleShape),
                        ) { Text("取消") }
                        Button(
                            onClick = { runtime.applyProposal(proposal.id) },
                            enabled = !state.applying && !state.busy,
                            modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                        ) {
                            if (state.applying) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                when (proposal.kind) {
                                    "UNDO" -> "确认撤销"
                                    "SETTINGS" -> "应用这些改动"
                                    "SLEEP_TIMER" -> "开始计时"
                                    "PLAYBACK_RECOVERY" -> "执行恢复"
                                    "LYRICS_OFFSET" -> "应用偏移"
                                    "FAVORITE" -> if (proposal.items.singleOrNull()?.newRaw == "remove") "确认取消收藏" else "确认收藏"
                                    else -> "确认应用"
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HarnessProposalItemRow(item: HarnessProposalItem) {
    val label = item.title.ifBlank { item.trackTitle }
    val detail = when {
        item.oldDisplay.isNotBlank() && item.newDisplay.isNotBlank() && item.oldDisplay != item.newDisplay -> "${item.oldDisplay} → ${item.newDisplay}"
        item.newDisplay.isNotBlank() -> item.newDisplay
        else -> item.oldDisplay
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val (statusText, color) = when (item.status) {
            "applied" -> "已应用" to MaterialTheme.colorScheme.primary
            "skipped" -> "已跳过" to MaterialTheme.colorScheme.onSurfaceVariant
            "failed" -> "失败" to MaterialTheme.colorScheme.error
            else -> "" to Color.Unspecified
        }
        if (statusText.isNotBlank()) Text(statusText, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

// ---------------- 宽屏右栏 ----------------

@Composable
private fun HarnessSidePane(runtime: HarnessRuntime, state: HarnessUiState, modifier: Modifier, gutter: Dp, overlayBottom: Dp) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = gutter, end = gutter, top = 20.dp, bottom = (overlayBottom - 12.dp).coerceAtLeast(16.dp)),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "sideHead") {
                Column {
                    Text("本次会话", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        state.activeConfig?.let { "${it.title} · ${it.protocol.label}" } ?: "还没有接入模型",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val trace = when {
                state.trace.isNotEmpty() -> state.trace
                else -> state.session.messages.lastOrNull { it.trace.isNotEmpty() }?.trace.orEmpty()
            }
            if (trace.isNotEmpty()) {
                item(key = "sideTrace") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("工具轨迹", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        HarnessTraceList(trace)
                    }
                }
            }
            val proposals = state.proposals.takeLast(3)
            if (proposals.isNotEmpty()) {
                itemsIndexed(proposals, key = { _, p -> "sideP:${p.id}" }) { _, proposal ->
                    HarnessProposalCard(proposal, state, runtime)
                }
            }
            val drafts = state.session.draftPlaylists.takeLast(2)
            if (drafts.isNotEmpty()) {
                itemsIndexed(drafts, key = { _, draft -> "sideDraft:${draft.id}" }) { _, draft ->
                    HarnessDraftPlaylistCard(draft, state, runtime)
                }
            }
            state.receipt?.let { receipt ->
                item(key = "receipt") {
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("最近回执 · ${receipt.items.size} 项", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            receipt.items.takeLast(4).forEach { item ->
                                Text("${item.title}：${item.newDisplay}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("想撤销可以在对话里说“撤销刚才的设置”", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (state.session.messages.isEmpty() && proposals.isEmpty()) {
                item(key = "sideEmpty") {
                    Text(
                        "对话和结果会显示在左边；待确认的提议、工具轨迹和最近一次回执会留在这里。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ---------------- 输入区 ----------------

@Composable
private fun HarnessComposer(
    state: HarnessUiState,
    runtime: HarnessRuntime,
    onPickImage: () -> Unit,
    onScreenshot: () -> Unit,
    onOpenVoice: () -> Unit,
    bottomPadding: Dp,
    horizontalPadding: Dp,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (state.attachments.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.attachments.forEach { att ->
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (att.meta.kind == "AUDIO") Icons.Filled.Mic else if (att.meta.source == "APP_SCREENSHOT") Icons.Filled.Screenshot else Icons.Filled.Image,
                                    null,
                                    Modifier.padding(start = 8.dp).size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(att.meta.label, Modifier.padding(horizontal = 6.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                IconButton(onClick = { runtime.removeAttachment(att.meta.id) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.Close, "移除${att.meta.label}", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onPickImage, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Image, "添加图片") }
                IconButton(onClick = onScreenshot, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Screenshot, "截取当前界面") }
                IconButton(onClick = onOpenVoice, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Mic, "语音输入") }
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = runtime::setDraft,
                    modifier = Modifier.weight(1f).tvFieldFocusExit().tvFocusRing(RoundedCornerShape(24.dp)),
                    placeholder = { Text(if (state.connected) "问问 myHarness…" else "先接入模型") },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (!state.busy && (state.draft.isNotBlank() || state.attachments.isNotEmpty())) runtime.send() }),
                )
                if (state.busy) {
                    FilledTonalIconButton(onClick = runtime::stop, modifier = Modifier.size(48.dp).tvFocusRing(CircleShape)) {
                        Icon(Icons.Filled.Stop, "停止")
                    }
                } else {
                    FilledIconButton(
                        onClick = runtime::send,
                        enabled = state.draft.isNotBlank() || state.attachments.isNotEmpty(),
                        modifier = Modifier.size(48.dp).tvFocusRing(CircleShape),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, "发送")
                    }
                }
            }
        }
    }
}

@Composable
private fun HarnessRecommendationCard(
    card: HarnessRecommendation,
    runtime: HarnessRuntime,
    resultFocus: FocusRequester,
    enabled: Boolean,
) {
    val result = if (LocalAppWindow.current.isTv) {
        Modifier.focusRequester(resultFocus).readableFocus(RoundedCornerShape(8.dp)).padding(4.dp)
    } else Modifier
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(card.song, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                IconButton(
                    onClick = { runtime.dismissRecommendation(card.id) },
                    enabled = enabled,
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Icon(Icons.Filled.Close, "关闭推荐") }
            }
            if (card.playlist.isNotBlank()) {
                Text(card.playlist, if (card.status.isBlank()) result else Modifier, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(card.source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (card.reason.isNotBlank()) Text(card.reason, style = MaterialTheme.typography.bodyMedium)
            }
            if (card.status.isNotBlank()) Text(card.status, result, style = MaterialTheme.typography.bodyMedium)
            if (card.canAdd || card.manual) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { if (card.canAdd) runtime.addRecommendation(card.id) else runtime.pickPlaylist(card.id) },
                        enabled = enabled,
                        modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(CircleShape),
                    ) { Text(if (card.canAdd) "加入歌单" else "手动选择") }
                    if (card.canRetry) {
                        TextButton(
                            onClick = { runtime.retryRecommendation(card.id) },
                            enabled = enabled,
                            modifier = Modifier.tvFocusRing(CircleShape),
                        ) { Text(if (card.canAdd) "换一个" else "重试") }
                    }
                }
            }
            if (card.needsSettings) {
                TextButton(onClick = { runtime.navigate("settings/ai") }, modifier = Modifier.tvFocusRing(CircleShape)) {
                    Text("打开 AI 设置")
                }
            }
        }
    }
}
// ---------------- 确认与语音面板 ----------------

@Composable
private fun HarnessPermissionDialog(request: HarnessPermissionRequest, tv: Boolean, runtime: HarnessRuntime) {
    val classification = request.key == "playlist_classify"
    val dismissFocus = remember { FocusRequester() }
    LaunchedEffect(request.id, tv) {
        if (tv) dismissFocus.requestFocusWithRetry()
    }
    AppAlertDialog(
        onDismissRequest = { runtime.answerPermission(false) },
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(if (classification) "允许歌单分类？" else "需要你的确认") },
        text = {
            if (classification) {
                Text("${request.label}。\n允许后会记住此服务，可在「权限与数据」中撤回。拒绝只跳过本次分类，不影响收藏。")
            } else {
                Text("允许把「${request.label}」发给当前模型吗？\n本次允许只对这一次请求有效，不会改变权限设置。")
            }
        },
        confirmButton = {
            TextButton(onClick = { runtime.answerPermission(true) }, modifier = Modifier.tvFocusRing(CircleShape)) { Text(if (classification) "允许并记住" else "允许本次") }
        },
        dismissButton = {
            TextButton(
                onClick = { runtime.answerPermission(false) },
                modifier = Modifier.focusRequester(dismissFocus).tvFocusRing(CircleShape),
            ) { Text(if (classification) "跳过本次" else "不允许") }
        },
    )
}

@Composable
private fun HarnessSessionsSheet(state: HarnessUiState, runtime: HarnessRuntime, onDismiss: () -> Unit) {
    AdaptiveSheet(onDismiss = onDismiss, title = "会话", subtitle = "最近 10 个会话，只保存在本机") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ListRow(
                title = "新对话",
                index = 0,
                count = state.sessions.size + 2,
                onClick = { runtime.newSession(); onDismiss() },
                icon = Icons.Filled.Add,
                iconTone = IconTone.Primary,
                showChevron = false,
                singleLine = true,
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(state.sessions, key = { _, s -> s.id }) { index, session ->
                    val current = session.id == state.session.id
                    ListRow(
                        title = session.title.ifBlank { "新对话" },
                        index = index + 1,
                        count = state.sessions.size + 2,
                        onClick = { runtime.switchSession(session.id); onDismiss() },
                        selected = current,
                        summary = "${session.messages.size} 条 · ${relativeTime(session.updatedAt).ifBlank { "刚刚" }}",
                        value = if (current) "当前" else "",
                        showChevron = !current,
                        singleLine = true,
                    )
                }
            }
            ListRow(
                title = "清空当前会话",
                index = state.sessions.size + 1,
                count = state.sessions.size + 2,
                onClick = { runtime.clearSession(); onDismiss() },
                icon = Icons.Filled.DeleteSweep,
                iconTone = IconTone.Error,
                summary = "删除这段对话和未发送附件，不影响收藏与听歌记录",
                showChevron = false,
                singleLine = true,
            )
        }
    }
}

@Composable
private fun HarnessVoiceSheet(
    runtime: HarnessRuntime,
    state: HarnessUiState,
    activity: Activity?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val window = LocalAppWindow.current
    val supportsAudio = state.activeConfig?.supportsAudio == true
    var mode by remember { mutableStateOf(if (supportsAudio) "native" else "text") }
    var recording by remember { mutableStateOf(false) }
    var transcript by remember { mutableStateOf("") }
    var partial by remember { mutableStateOf("") }
    var level by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf("") }
    var pausedForVoice by remember { mutableStateOf(false) }
    val speech = remember { HarnessSpeechRecognizer(context) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val autoStopHandler = remember { arrayOf<() -> Unit>({}) }
    val recorder = remember {
        HarnessAudioRecorder(
            onLevel = { lvl -> mainHandler.post { level = lvl } },
            onAutoStop = { mainHandler.post { autoStopHandler[0]() } },
        )
    }
    autoStopHandler[0] = {
        if (recording) {
            recording = false
            val rec = recorder.stop()
            if (rec != null) runtime.addPendingAudioForDraft(rec.bytes, rec.durationMs)
            onDismiss()
        }
    }
    DisposableEffect(Unit) {
        speech.onPartial = { partial = it }
        speech.onFinal = {
            recording = false
            partial = ""
            transcript = it
            speech.destroy()
        }
        speech.onError = {
            recording = false
            partial = ""
            error = it
        }
        speech.onEnd = { recording = false }
        onDispose {
            speech.cancel()
            speech.destroy()
            recorder.cancel()
            if (pausedForVoice && activity != null) {
                // 录音只是借用了播放现场：取消或完成后按刚才是否在播放恢复
                runtime.host.actions.ensurePlaying()
                pausedForVoice = false
            }
        }
    }
    fun pausePlaybackIfNeeded() {
        if (!pausedForVoice && runtime.host.state.playing) {
            runtime.host.actions.transport("pause")
            pausedForVoice = true
        }
    }
    fun startTextRecognition() {
        error = ""
        partial = ""
        transcript = ""
        pausePlaybackIfNeeded()
        recording = true
        speech.start()
    }
    fun startNativeRecording() {
        error = ""
        level = 0f
        pausePlaybackIfNeeded()
        val ok = recorder.start()
        if (!ok) {
            error = "录音启动失败：这台设备没有可用的麦克风"
        } else {
            recording = true
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (mode == "native") startNativeRecording() else startTextRecognition()
        } else {
            error = "需要麦克风权限才能语音输入"
        }
    }
    val onStart: () -> Unit = {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (mode == "native") startNativeRecording() else startTextRecognition()
        } else {
            permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }
    val onStop: () -> Unit = {
        if (mode == "native") {
            recording = false
            val rec = recorder.stop()
            if (rec != null) {
                runtime.addPendingAudioForDraft(rec.bytes, rec.durationMs)
                onDismiss()
            } else {
                error = "没有录到声音"
            }
        } else {
            speech.stop()
        }
    }
    AdaptiveSheet(
        onDismiss = {
            if (recording) {
                if (mode == "native") recorder.cancel() else speech.cancel()
            }
            onDismiss()
        },
        title = "语音输入",
        subtitle = if (mode == "native") "录音会作为音频附件发送给支持原生音频的模型" else "先转成可编辑文字，确认后再发送",
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MusicChip(text = "转文字", selected = mode == "text", onClick = { if (!recording) { mode = "text"; error = "" } })
                MusicChip(
                    text = "原生音频",
                    selected = mode == "native",
                    description = if (supportsAudio) "发送录音给支持音频的模型" else "当前模型未通过原生音频测试",
                    onClick = { if (!recording) { mode = "native"; error = "" } },
                )
            }
            if (mode == "native" && !supportsAudio) {
                Text(
                    "当前模型没有通过原生音频测试。可以先去“接入模型”里测试并开启，或先用转文字模式。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (mode == "text") {
                OutlinedTextField(
                    value = if (recording && partial.isNotBlank()) partial else transcript,
                    onValueChange = { if (!recording) transcript = it },
                    modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(20.dp)),
                    label = { Text(if (recording) "正在听…" else "转写文字（可编辑）") },
                    placeholder = { Text("点下面的按钮开始说话") },
                    minLines = 2,
                    maxLines = 5,
                    shape = RoundedCornerShape(20.dp),
                )
                if (!recording && transcript.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                runtime.setDraft(listOf(state.draft, transcript).filter { it.isNotBlank() }.joinToString(" "))
                                onDismiss()
                            },
                            modifier = Modifier.tvFocusRing(CircleShape),
                        ) { Text("填入输入框") }
                        Button(
                            onClick = {
                                runtime.send(transcript)
                                onDismiss()
                            },
                            enabled = state.connected && !state.busy,
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(24.dp)),
                        ) { Text("直接发送") }
                    }
                }
            } else {
                Text(
                    if (recording) "正在录音…最多 60 秒" else "点开始录音，完成后作为附件放进输入区",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (recording) {
                LinearProgressIndicator(progress = { level.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)))
            }
            if (error.isNotBlank()) {
                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (recording) {
                    Button(
                        onClick = onStop,
                        modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                    ) {
                        Icon(Icons.Filled.Stop, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (mode == "native") "完成" else "停止识别")
                    }
                } else {
                    Button(
                        onClick = onStart,
                        enabled = mode == "text" || supportsAudio,
                        modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                    ) {
                        Icon(Icons.Filled.Mic, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (mode == "native") "开始录音" else "开始说话")
                    }
                }
                TextButton(onClick = { if (recording) { if (mode == "native") recorder.cancel() else speech.cancel(); recording = false }; onDismiss() }, modifier = Modifier.tvFocusRing(CircleShape)) {
                    Text("取消")
                }
            }
            if (window.isTv) {
                Text("电视上没有麦克风时，可以用“手机辅助输入”或遥控器打字。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
