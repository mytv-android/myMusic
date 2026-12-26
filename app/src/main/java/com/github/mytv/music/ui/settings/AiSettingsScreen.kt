package com.github.mytv.music.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.ai.AiClient
import com.github.mytv.music.data.ai.AiSuggestionException
import com.github.mytv.music.data.ai.AiSettings
import com.github.mytv.music.data.ai.AiWebSearchMode
import com.github.mytv.music.data.ai.resolveClassificationSettings
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.IconTone
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.SegmentedGroup
import com.github.mytv.music.ui.components.SwitchRow
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.harness.HarnessConfigPickerSheet
import com.github.mytv.music.ui.harness.rememberHarnessRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 「设置 → AI 助手」：聊天模型、歌单分类和权限的统一入口。
 *
 * 连接和密钥只在共享模型列表里（运行时的 configs），这里不出现地址、模型名和 API Key，
 * 分类用途只记选中的那一项（[AiSettings.configId]）。聊天模型的选择直接改运行时，
 * 分类模型的选择随「保存」一起落盘，两边互不影响。
 */
@Composable
internal fun AiSettingsScreen(
    actions: MusicActions,
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenPermissions: () -> Unit,
    embedded: Boolean = false,
) {
    val runtime = rememberHarnessRuntime()
    val state by runtime.state.collectAsState()
    val savedSettings by runtime.classification.collectAsState()
    val classificationAllowed by runtime.classificationAllowed.collectAsState()
    // 以已保存的分类设置为准：保存成功后或启动迁移补写后，表单回到落盘的那一份
    var draft by remember(savedSettings) { mutableStateOf(savedSettings) }
    var saved by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf("") }
    var classifyBusy by remember { mutableStateOf(false) }
    var classifyTest by remember { mutableStateOf("") }
    var classifyTestOk by remember { mutableStateOf(false) }
    var chatPicker by remember { mutableStateOf(false) }
    var classifyPicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun edit(next: AiSettings) {
        draft = next
        saved = false
        classifyTest = ""
    }

    val chatConfig = state.activeConfig
    val classifyConfig = state.configs.firstOrNull { it.id == draft.configId }
    val classifyChosen = draft.configId.isNotBlank()

    SettingsPage(SettingsSection.Ai, embedded, onBack) {
        item(key = "aiNote", contentType = "note") {
            SettingsNote(
                "聊天模型选好即生效。分类模型和规则需点「保存 AI 设置」。分类时会发送歌曲信息、歌单名和少量曲目样本。",
            )
        }
        item(key = "aiModels", contentType = "settingRow") {
            SegmentedGroup {
                ListRow(
                    title = "聊天模型",
                    index = 0,
                    count = 4,
                    onClick = { if (state.configs.isEmpty()) onOpenModels() else chatPicker = true },
                    icon = Icons.Filled.SmartToy,
                    iconTone = IconTone.Primary,
                    summary = chatConfig?.let { "${it.title} · ${it.protocol.label}" }
                        ?: "还未选择聊天模型",
                )
                ListRow(
                    title = "分类模型",
                    index = 1,
                    count = 4,
                    onClick = { if (state.configs.isEmpty()) onOpenModels() else classifyPicker = true },
                    icon = Icons.Filled.AutoAwesome,
                    iconTone = IconTone.Primary,
                    summary = when {
                        !classifyChosen -> "还未选择分类模型"
                        // 删掉分类模型后分类会暂停，这里必须给出重选入口，不能让开关悄悄指到别的模型
                        classifyConfig == null -> "原模型已删除，请重新选择"
                        else -> "${classifyConfig.title} · ${classifyConfig.protocol.label}"
                    },
                )
                ListRow(
                    title = "接入与管理模型",
                    index = 2,
                    count = 4,
                    onClick = onOpenModels,
                    icon = Icons.Filled.Tune,
                    iconTone = IconTone.Secondary,
                    summary = "共 ${state.configs.size} 项，可新增、测试或编辑",
                )
                ListRow(
                    title = "权限与数据",
                    index = 3,
                    count = 4,
                    onClick = onOpenPermissions,
                    icon = Icons.Filled.Shield,
                    iconTone = IconTone.Secondary,
                    summary = "控制模型能看到的数据与浏览记录",
                )
            }
        }
        item(key = "aiOptions", contentType = "settingRow") {
            SegmentedGroup {
                SwitchRow(
                    title = "启用 AI 推荐",
                    checked = draft.enabled,
                    onCheckedChange = { edit(draft.copy(enabled = it)) },
                    index = 0,
                    count = 2,
                    icon = Icons.Filled.AutoAwesome,
                    summary = "在「加到歌单」里显示推荐按钮",
                )
                SwitchRow(
                    title = "收藏时自动分类",
                    checked = draft.autoClassifyOnFavorite,
                    onCheckedChange = { edit(draft.copy(autoClassifyOnFavorite = it)) },
                    index = 1,
                    count = 2,
                    // 已经开着时即使没选模型也要能关掉，否则分类模型被删后开关会卡在打开状态
                    enabled = draft.enabled && (classifyConfig != null || draft.autoClassifyOnFavorite),
                    summary = when {
                        !draft.enabled -> "先开启 AI 推荐"
                        classifyConfig == null -> "先选择分类模型"
                        else -> "自动加入来源平台的一张个人歌单，没有合适的就只收藏"
                    },
                )
            }
        }
        item(key = "aiForm", contentType = "settingRow") {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = draft.promptTemplate,
                    onValueChange = { edit(draft.copy(promptTemplate = it)) },
                    modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(20.dp)),
                    label = { Text("分类规则（可选）") },
                    placeholder = { Text("优先按语言或年代分类，现场版归入现场。") },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(20.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = { edit(draft.copy(promptTemplate = "")) },
                        modifier = Modifier.tvFocusRing(CircleShape),
                    ) { Text("清空规则") }
                }
                Text("网页搜索", style = MaterialTheme.typography.titleMedium)
                ConnectedToggleGroup(
                    options = AiWebSearchMode.entries,
                    selected = draft.webSearch,
                    onSelect = { edit(draft.copy(webSearch = it)) },
                    label = {
                        when (it) {
                            AiWebSearchMode.Off -> "关闭"
                            AiWebSearchMode.Native -> "服务自带"
                            AiWebSearchMode.Tavily -> "Tavily"
                            AiWebSearchMode.AnySearch -> "AnySearch"
                            AiWebSearchMode.Keenable -> "Keenable"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                when (draft.webSearch) {
                    AiWebSearchMode.Tavily -> OutlinedTextField(
                        value = draft.tavilyApiKey,
                        onValueChange = { edit(draft.copy(tavilyApiKey = it)) },
                        modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(20.dp)),
                        label = { Text("Tavily API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                    )
                    AiWebSearchMode.AnySearch -> OutlinedTextField(
                        value = draft.anySearchApiKey,
                        onValueChange = { edit(draft.copy(anySearchApiKey = it)) },
                        modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(20.dp)),
                        label = { Text("AnySearch API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                    )
                    AiWebSearchMode.Keenable -> OutlinedTextField(
                        value = draft.keenableApiKey,
                        onValueChange = { edit(draft.copy(keenableApiKey = it)) },
                        modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(20.dp)),
                        label = { Text("Keenable API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                    )
                    else -> Unit
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                classifyBusy = true
                                val sample = draft
                                classifyTest = ""
                                try {
                                    // 先解析成带连接与密钥的快照再测；草稿不落盘，也不更换任何用途的选择
                                    AiClient().testConnection(
                                        runtime.store.resolveClassificationSettings(draft.copy(enabled = true)),
                                    )
                                    if (draft != sample) return@launch
                                    classifyTest = "分类模型测试通过"
                                    classifyTestOk = true
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    if (draft != sample) return@launch
                                    classifyTest = (error as? AiSuggestionException)?.message ?: "分类模型测试失败，请检查模型设置"
                                    classifyTestOk = false
                                } finally {
                                    classifyBusy = false
                                }
                            }
                        },
                        enabled = !classifyBusy && classifyConfig != null,
                        modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                    ) { Text(if (classifyBusy) "正在测试…" else "测试分类模型") }
                    Text(
                        "只发送固定样本，不读取你的歌单",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (classifyTest.isNotBlank()) {
                    Text(
                        classifyTest,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (classifyTestOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = {
                        scope.launch {
                            saveError = ""
                            try {
                                // 表单不持有连接信息：保存时清掉旧地址、模型和密钥，只写选中的 configId
                                actions.saveAiSettings(draft.copy(baseUrl = "", model = "", apiKey = ""))
                                saved = true
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                saveError = "保存失败，原设置已保留，请重试"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                ) { Text(if (saved) "已保存" else "保存 AI 设置") }
                if (saveError.isNotBlank()) {
                    Text(saveError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item(key = "aiAuth", contentType = "settingRow") {
            ListRow(
                title = "歌单分类授权",
                index = 0,
                count = 1,
                onClick = if (classificationAllowed) ({ runtime.revokeClassificationAccess() }) else null,
                icon = Icons.Filled.Shield,
                iconTone = if (classificationAllowed) IconTone.Primary else IconTone.Secondary,
                summary = if (classificationAllowed) {
                    "已允许对话使用分类服务，点此撤回"
                } else {
                    "首次从对话发起分类时会询问"
                },
                value = if (classificationAllowed) "已授权" else "未授权",
                showChevron = false,
            )
        }
        item(key = "aiPrivacy", contentType = "note") {
            SettingsNote("开启网页搜索后，搜索服务会收到歌名和艺人。")
        }
    }

    if (chatPicker) {
        HarnessConfigPickerSheet(
            title = "选择聊天模型",
            subtitle = "选好即生效，不影响分类模型",
            configs = state.configs,
            selectedId = state.activeConfigId,
            onSelect = { runtime.setActiveConfig(it) },
            onDismiss = { chatPicker = false },

        )
    }
    if (classifyPicker) {
        HarnessConfigPickerSheet(
            title = "选择分类模型",
            subtitle = "保存后用于歌单推荐和收藏时自动分类",
            configs = state.configs,
            selectedId = draft.configId,
            onSelect = { edit(draft.copy(configId = it)) },
            onDismiss = { classifyPicker = false },
        )
    }
}
