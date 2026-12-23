package com.github.mytv.music.ui.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.music.harness.HarnessAccess
import com.github.mytv.music.harness.HarnessConfig
import com.github.mytv.music.harness.HarnessPermissions
import com.github.mytv.music.harness.HarnessProtocol
import com.github.mytv.music.harness.HarnessReasoning
import com.github.mytv.music.ui.MusicChip
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.IconTone
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.SwitchRow
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing

// ---------------- 模型配置列表 ----------------

@Composable
fun HarnessModelsScreen(onBack: () -> Unit, onEdit: (String) -> Unit, onOpenPermissions: () -> Unit) {
    val runtime = rememberHarnessRuntime()
    val state by runtime.state.collectAsState()
    val window = LocalAppWindow.current
    val total = state.configs.size + 2
    PageScaffold(title = "接入模型", subtitle = "myHarness 使用你自己接入的模型端点", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = window.gutter,
                end = window.gutter,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "note", contentType = "note") {
                Text(
                    "支持 OpenAI Chat / Responses、Anthropic Messages、Gemini、Ollama 和 Azure OpenAI。API Key 只保存在本机 Android Keystore 里，不进同步、不进备份，也不会写进日志。",
                    Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(state.configs, key = { _, c -> "cfg:${c.id}" }, contentType = { _, _ -> "config" }) { index, cfg ->
                val active = cfg.id == state.activeConfigId
                ListRow(
                    title = cfg.title,
                    index = index,
                    count = total,
                    onClick = { onEdit(cfg.id) },
                    icon = Icons.Filled.SmartToy,
                    iconTone = if (active) IconTone.Primary else IconTone.Secondary,
                    selected = active,
                    summary = listOf(
                        cfg.protocol.label,
                        cfg.model.ifBlank { "未填模型" },
                        when {
                            cfg.connected -> "已连接"
                            cfg.verifiedAt > 0 -> "连接测试未通过"
                            else -> "未测试"
                        },
                    ).joinToString(" · "),
                    value = if (active) "当前" else "",
                )
            }
            item(key = "add", contentType = "config") {
                ListRow(
                    title = "接入我的模型",
                    index = state.configs.size,
                    count = total,
                    onClick = { onEdit("new") },
                    icon = Icons.Filled.Add,
                    iconTone = IconTone.Primary,
                    summary = "填写地址、模型与 API Key，并测试连接",
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            item(key = "permissions", contentType = "config") {
                ListRow(
                    title = "权限与数据范围",
                    index = state.configs.size + 1,
                    count = total,
                    onClick = onOpenPermissions,
                    icon = Icons.Filled.Shield,
                    iconTone = IconTone.Secondary,
                    summary = "控制模型能看到的数据与浏览记录",
                )
            }
        }
    }
}

// ---------------- 模型编辑 ----------------

@Composable
fun HarnessModelEditScreen(configId: String?, onBack: () -> Unit) {
    val runtime = rememberHarnessRuntime()
    val state by runtime.state.collectAsState()
    val window = LocalAppWindow.current
    LaunchedEffect(configId) { runtime.clearTestSteps() }
    val existing = remember(configId) { state.configs.firstOrNull { it.id == configId } }
    val isNew = existing == null
    var draft by remember(configId) { mutableStateOf(existing ?: runtime.newConfigDraft()) }
    var apiKey by remember(configId) { mutableStateOf("") }
    val hasSavedKey = remember(configId) { existing?.let { runtime.apiKeyFor(it.id).isNotBlank() } == true }
    var keyVisible by remember { mutableStateOf(false) }
    var protocolSheet by remember { mutableStateOf(false) }
    var reasoningSheet by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val live = state.configs.firstOrNull { it.id == draft.id }
    val testing = state.testing
    val steps = state.testSteps
    val normalizedUrl = draft.baseUrl.trim().trimEnd('/')
    val editedAfterTest = live == null ||
        live.model != draft.model.trim() ||
        live.baseUrl != normalizedUrl ||
        live.protocol != draft.protocol ||
        live.deployment != draft.deployment.trim() ||
        live.apiVersion != draft.apiVersion.trim() ||
        live.azureResponses != draft.azureResponses ||
        live.reasoning != draft.reasoning
    val verifiedNow = live?.verified == true && !editedAfterTest
    val keyOk = !draft.protocol.needsKey || hasSavedKey || apiKey.isNotBlank()
    val canSave = draft.baseUrl.isNotBlank() && (draft.model.isNotBlank() || (draft.protocol == HarnessProtocol.AZURE_OPENAI && draft.deployment.isNotBlank())) && keyOk

    PageScaffold(
        title = if (isNew) "接入我的模型" else "编辑模型",
        subtitle = draft.protocol.label,
        onBack = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = window.gutter,
                end = window.gutter,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "protocol") {
                ListRow(
                    title = "协议",
                    index = 0,
                    count = 1,
                    onClick = { protocolSheet = true },
                    icon = Icons.Filled.SmartToy,
                    iconTone = IconTone.Primary,
                    summary = draft.protocol.defaultBaseUrl,
                    value = draft.protocol.label,
                )
            }
            item(key = "fields") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HarnessField(
                        label = "名称（可选）",
                        value = draft.name,
                        onChange = { draft = draft.copy(name = it) },
                        placeholder = "例如：我的网关",
                    )
                    HarnessField(
                        label = if (draft.protocol == HarnessProtocol.OLLAMA) "服务地址" else "服务地址（Base URL）",
                        value = draft.baseUrl,
                        onChange = { draft = draft.copy(baseUrl = it) },
                        placeholder = draft.protocol.defaultBaseUrl,
                    )
                    if (draft.protocol == HarnessProtocol.AZURE_OPENAI) {
                        HarnessField(
                            label = "部署名（deployment）",
                            value = draft.deployment,
                            onChange = { draft = draft.copy(deployment = it) },
                            placeholder = "my-gpt-deployment",
                        )
                        HarnessField(
                            label = "API 版本（api-version）",
                            value = draft.apiVersion,
                            onChange = { draft = draft.copy(apiVersion = it) },
                            placeholder = "2024-10-21",
                        )
                    } else {
                        HarnessField(
                            label = "模型名",
                            value = draft.model,
                            onChange = { draft = draft.copy(model = it) },
                            placeholder = when (draft.protocol) {
                                HarnessProtocol.ANTHROPIC_MESSAGES -> "claude-sonnet-5-5"
                                HarnessProtocol.GEMINI -> "gemini-2.5-flash"
                                HarnessProtocol.OLLAMA -> "qwen2.5:7b"
                                else -> "gpt-4.1-mini"
                            },
                        )
                    }
                    if (draft.protocol != HarnessProtocol.OLLAMA) {
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(20.dp)),
                            label = { Text(if (hasSavedKey) "API Key（已保存，留空不修改）" else "API Key") },
                            placeholder = { Text(if (hasSavedKey) "••••••••" else "只保存在本机 Keystore") },
                            singleLine = true,
                            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { keyVisible = !keyVisible }, modifier = Modifier.tvFocusRing(CircleShape)) {
                                    Icon(if (keyVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (keyVisible) "隐藏 Key" else "显示 Key")
                                }
                            },
                            shape = RoundedCornerShape(20.dp),
                        )
                    }
                }
            }
            item(key = "reasoning") {
                ListRow(
                    title = "推理级别",
                    index = 0,
                    count = 1,
                    onClick = { reasoningSheet = true },
                    icon = Icons.Filled.Psychology,
                    iconTone = IconTone.Secondary,
                    summary = draft.reasoning.summary,
                    value = draft.reasoning.label,
                )
            }
            item(key = "switches") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SwitchRow(
                        title = "流式请求",
                        checked = draft.stream,
                        onCheckedChange = { draft = draft.copy(stream = it) },
                        index = 0,
                        count = 1,
                        summary = "边生成边显示；关闭后一次性返回",
                    )
                    SwitchRow(
                        title = "允许局域网 HTTP",
                        checked = draft.allowLanHttp,
                        onCheckedChange = { draft = draft.copy(allowLanHttp = it) },
                        index = 0,
                        count = 1,
                        modifier = Modifier.padding(top = 8.dp),
                        summary = "只对本机 / 私网地址放开 HTTP；公网地址始终要求 HTTPS",
                    )
                    SwitchRow(
                        title = "支持图片输入",
                        checked = draft.supportsImage,
                        onCheckedChange = { draft = draft.copy(supportsImage = it) },
                        index = 0,
                        count = 1,
                        modifier = Modifier.padding(top = 8.dp),
                        summary = "测试连接会发一张 64×64 的纯色图验证；通过后可在对话里附加图片和截图",
                    )
                    SwitchRow(
                        title = "支持原生音频",
                        checked = draft.supportsAudio,
                        onCheckedChange = { draft = draft.copy(supportsAudio = it) },
                        index = 0,
                        count = 1,
                        modifier = Modifier.padding(top = 8.dp),
                        summary = "测试连接会发一段静音 WAV 验证；通过后可直接发送录音（不支持时仍可用语音转文字）",
                    )
                    if (draft.protocol == HarnessProtocol.AZURE_OPENAI) {
                        SwitchRow(
                            title = "使用 Responses 接口",
                            checked = draft.azureResponses,
                            onCheckedChange = { draft = draft.copy(azureResponses = it) },
                            index = 0,
                            count = 1,
                            modifier = Modifier.padding(top = 8.dp),
                            summary = "关闭时走部署的 chat/completions，开启时走 /openai/responses",
                        )
                    }
                }
            }
            item(key = "test") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                runtime.testConnection(draft, apiKey.ifBlank { null })
                            },
                            enabled = !testing && draft.baseUrl.isNotBlank() && (draft.model.isNotBlank() || draft.deployment.isNotBlank()),
                            modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                        ) {
                            if (testing) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (testing) "正在测试…" else "测试连接")
                        }
                        if (verifiedNow) {
                            Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                            Text("已通过，可以开始对话", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (steps.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("连接测试", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                steps.forEach { step ->
                                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(
                                            when (step.state) {
                                                "done" -> Icons.Filled.Check
                                                "error" -> Icons.Filled.ErrorOutline
                                                "running" -> Icons.Filled.History
                                                else -> Icons.Filled.History
                                            },
                                            null,
                                            Modifier.size(18.dp),
                                            tint = when (step.state) {
                                                "done" -> MaterialTheme.colorScheme.primary
                                                "error" -> MaterialTheme.colorScheme.error
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(step.label, style = MaterialTheme.typography.labelLarge)
                                            Text(
                                                step.value,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (step.state == "error") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (live != null && live.verifiedAt > 0 && !live.verified && !testing) {
                        Text(
                            "上次连接测试没有通过。修好地址 / Key / 模型名后再测一次。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            item(key = "actions") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val normalized = draft.copy(
                                name = draft.name.trim(),
                                baseUrl = normalizedUrl,
                                model = draft.model.trim(),
                                deployment = draft.deployment.trim(),
                                apiVersion = draft.apiVersion.trim(),
                                verified = verifiedNow,
                                verifiedAt = if (verifiedNow) live?.verifiedAt ?: 0L else 0L,
                            )
                            runtime.saveConfig(normalized, apiKey.ifBlank { null })
                            onBack()
                        },
                        enabled = canSave,
                        modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                    ) { Text("保存并设为当前") }
                    TextButton(onClick = onBack, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
                }
            }
            if (!isNew) {
                item(key = "delete") {
                    ListRow(
                        title = "删除这个配置",
                        index = 0,
                        count = 1,
                        onClick = { confirmDelete = true },
                        icon = Icons.Filled.Delete,
                        iconTone = IconTone.Error,
                        danger = true,
                        summary = "同时删除保存在本机的 API Key",
                        showChevron = false,
                    )
                }
            }
        }
    }

    if (protocolSheet) {
        AdaptiveSheet(onDismiss = { protocolSheet = false }, title = "选择协议", subtitle = "按端点类型适配请求格式与流式事件") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                HarnessProtocol.entries.forEachIndexed { index, protocol ->
                    val selected = protocol == draft.protocol
                    ListRow(
                        title = protocol.label,
                        index = index,
                        count = HarnessProtocol.entries.size,
                        onClick = {
                            val oldDefault = draft.protocol.defaultBaseUrl
                            draft = draft.copy(
                                protocol = protocol,
                                baseUrl = if (draft.baseUrl.isBlank() || draft.baseUrl.trim().trimEnd('/') == oldDefault) protocol.defaultBaseUrl else draft.baseUrl,
                                allowLanHttp = protocol == HarnessProtocol.OLLAMA || draft.allowLanHttp,
                                azureResponses = if (protocol == HarnessProtocol.AZURE_OPENAI) draft.azureResponses else false,
                            )
                            protocolSheet = false
                        },
                        icon = Icons.Filled.SmartToy,
                        iconTone = if (selected) IconTone.Primary else IconTone.Secondary,
                        summary = protocol.defaultBaseUrl,
                        selected = selected,
                        value = if (selected) "当前" else "",
                        showChevron = false,
                    )
                }
                Text(
                    "Ollama 只接受本机或局域网地址；其他协议默认强制 HTTPS。",
                    Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (reasoningSheet) {
        AdaptiveSheet(onDismiss = { reasoningSheet = false }, title = "推理级别", subtitle = "按协议映射到 reasoning_effort / thinking / thinkingConfig，是否生效由端点决定") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                HarnessReasoning.entries.forEachIndexed { index, level ->
                    val selected = level == draft.reasoning
                    ListRow(
                        title = level.label,
                        index = index,
                        count = HarnessReasoning.entries.size,
                        onClick = {
                            draft = draft.copy(reasoning = level)
                            reasoningSheet = false
                        },
                        icon = Icons.Filled.Psychology,
                        iconTone = if (selected) IconTone.Primary else IconTone.Secondary,
                        summary = level.summary,
                        selected = selected,
                        value = if (selected) "当前" else "",
                        showChevron = false,
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AppAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这个配置？") },
            text = { Text("会从本机删除「${draft.title}」以及它保存的 API Key；当前会话里已有的对话不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = { runtime.deleteConfig(draft.id); confirmDelete = false; onBack() },
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
            },
        )
    }
}

@Composable
private fun HarnessField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "",
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(20.dp)),
        label = { Text(label) },
        placeholder = if (placeholder.isNotBlank()) ({ Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
        singleLine = true,
        shape = RoundedCornerShape(20.dp),
    )
}

// ---------------- 权限与数据范围 ----------------

private data class DataScope(val key: String, val title: String, val summary: String)

private val DataScopes = listOf(
    DataScope("playbackSnapshot", "当前播放与音频现场", "当前歌曲、播放状态、进度、候选来源、音量与输出方式"),
    DataScope("settingsValues", "设置项", "设置目录和当前可见的值（不含 API Key、Cookie 与账号凭据）"),
    DataScope("statsSummary", "听歌统计汇总", "听歌时长、播放次数、Top 歌手等汇总数字"),
    DataScope("searchTerms", "最近搜索词", "最近 20 个搜索词，没有时间戳"),
    DataScope("recentHistory", "最近播放", "最近听过的歌（只保留最后播放时间，不是完整流水）"),
    DataScope("browseSummary", "浏览记录汇总", "开启浏览记录后，发送按页面汇总的次数"),
    DataScope("rawPlayback", "原始播放事件", "指定区间里的逐条播放事件"),
    DataScope("diagnosticLogs", "诊断日志", "应用内日志与本应用进程 logcat，按级别、tag、关键词和时间筛选并脱敏；读取前按权限询问"),
)

private fun HarnessPermissions.accessFor(key: String): HarnessAccess = when (key) {
    "playbackSnapshot" -> playbackSnapshot
    "settingsValues" -> settingsValues
    "statsSummary" -> statsSummary
    "searchTerms" -> searchTerms
    "recentHistory" -> recentHistory
    "browseSummary" -> browseSummary
    "rawPlayback" -> rawPlayback
    "diagnosticLogs" -> diagnosticLogs
    else -> HarnessAccess.DENY
}

private fun HarnessPermissions.withAccess(key: String, access: HarnessAccess): HarnessPermissions = when (key) {
    "playbackSnapshot" -> copy(playbackSnapshot = access)
    "settingsValues" -> copy(settingsValues = access)
    "statsSummary" -> copy(statsSummary = access)
    "searchTerms" -> copy(searchTerms = access)
    "recentHistory" -> copy(recentHistory = access)
    "browseSummary" -> copy(browseSummary = access)
    "rawPlayback" -> copy(rawPlayback = access)
    "diagnosticLogs" -> copy(diagnosticLogs = access)
    else -> this
}

@Composable
fun HarnessPermissionsScreen(onBack: () -> Unit) {
    val runtime = rememberHarnessRuntime()
    val state by runtime.state.collectAsState()
    val window = LocalAppWindow.current
    val perms = state.permissions
    PageScaffold(title = "权限与数据", subtitle = "模型只拿到你允许发送的数据", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = window.gutter,
                end = window.gutter,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "note") {
                Text(
                    "账号 Cookie、API Key、签名 Token、数据库和任意 URL 永远不提供给模型；模型也只能调用内置工具。",
                    Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item(key = "scopeHead") {
                Text("数据范围", Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "允许：直接发送；每次询问：在发出去前弹窗等你点允许本次；不允许：模型拿不到这类数据。",
                    Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(DataScopes, key = { _, s -> "scope:${s.key}" }) { _, scope ->
                val current = perms.accessFor(scope.key)
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(scope.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(scope.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HarnessAccess.entries.forEach { option ->
                                MusicChip(
                                    text = option.label,
                                    selected = current == option,
                                    description = "${scope.title}：${option.label}",
                                    onClick = { runtime.updatePermissions(perms.withAccess(scope.key, option)) },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "actionHead") {
                Text("动作与记录", Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "助手不能直接播放、暂停或切歌。修改设置、收藏、歌词偏移和播放恢复永远先显示提议，经你确认后才执行；关闭下面的开关只会禁用对应动作。",
                    Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item(key = "actions") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SwitchRow(
                        title = "播放恢复提议",
                        checked = perms.playbackRecovery,
                        onCheckedChange = { runtime.updatePermissions(perms.copy(playbackRecovery = it)) },
                        index = 0,
                        count = 4,
                        summary = "允许生成原来源重试或切换候选来源的提议；仍需你确认，不会直接切歌",
                    )
                    SwitchRow(
                        title = "临时歌单",
                        checked = perms.temporaryPlaylists,
                        onCheckedChange = { runtime.updatePermissions(perms.copy(temporaryPlaylists = it)) },
                        index = 1,
                        count = 4,
                        summary = "允许助手筛选候选并生成临时歌单；只有你点播放或保存后才执行",
                    )
                    SwitchRow(
                        title = "记录浏览页面",
                        checked = perms.browseRecordEnabled,
                        onCheckedChange = { enabled ->
                            runtime.updatePermissions(perms.copy(browseRecordEnabled = enabled))
                            if (!enabled) runtime.showNotice("已关闭并清除浏览记录")
                        },
                        index = 2,
                        count = 4,
                        summary = "默认关闭；开启后只记页面名和时间，保留 90 天，存在本机独立目录，不进同步与备份",
                    )
                    SwitchRow(
                        title = "浏览记录包含内容标题",
                        checked = perms.browseRecordTitles,
                        onCheckedChange = { runtime.updatePermissions(perms.copy(browseRecordTitles = it)) },
                        index = 3,
                        count = 4,
                        enabled = perms.browseRecordEnabled,
                        summary = "开启后记录中文页面名（如“听歌统计”）；关闭时只记路由标识",
                    )
                }
            }
            item(key = "maintenance") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ListRow(
                        title = "清除浏览记录",
                        index = 0,
                        count = 2,
                        onClick = {
                            runtime.store.clearBrowseEvents()
                            runtime.showNotice("已清除本机的浏览记录")
                        },
                        icon = Icons.Filled.History,
                        iconTone = IconTone.Secondary,
                        summary = "删除已记录的全部浏览事件",
                        showChevron = false,
                    )
                    ListRow(
                        title = "清空当前会话",
                        index = 1,
                        count = 2,
                        onClick = {
                            runtime.clearSession()
                            runtime.showNotice("已清空当前对话和未发送附件")
                        },
                        icon = Icons.Filled.Delete,
                        iconTone = IconTone.Error,
                        summary = "删除当前对话消息与未发送附件；不影响收藏、播放历史与统计",
                        showChevron = false,
                    )
                }
            }
        }
    }
}
