package com.github.mytv.music.data.ai

import com.github.mytv.music.harness.HarnessConfig
import com.github.mytv.music.harness.HarnessEndpointPolicy
import com.github.mytv.music.harness.HarnessProtocol
import com.github.mytv.music.harness.HarnessStore
import com.github.mytv.music.harness.HarnessWire
import java.util.UUID

/** 调用方持久化这个返回值前，连接与密钥已落盘并回读验证；中断重试按完整请求身份复用。 */
internal fun HarnessStore.migrateClassificationSettings(legacy: AiSettings): AiSettings = synchronized(this) {
    if (legacy.configId.isNotBlank()) return@synchronized legacy.withoutLegacyConnection()
    if (legacy.baseUrl.isBlank() && legacy.model.isBlank() && legacy.apiKey.isBlank()) return@synchronized legacy
    val baseUrl = legacy.baseUrl.trim().trimEnd('/').removeSuffix("/chat/completions")
    val imported = HarnessConfig(
        id = "classification_" + UUID.randomUUID().toString().take(12),
        name = "原歌单分类模型",
        protocol = HarnessProtocol.OPENAI_CHAT,
        baseUrl = baseUrl,
        model = legacy.model.trim(),
        stream = false,
        allowLanHttp = isPrivateHttpEndpoint(baseUrl),
        supportsTools = false,
        maxTokens = 0,
    )
    val key = legacy.apiKey.trim()
    val existing = settings.value.configs.firstOrNull { config ->
        classificationIdentity(config) == classificationIdentity(imported) && apiKey(config.id).orEmpty().trim() == key
    }
    val selected = existing ?: imported.also { saveConfig(it, key) }
    check(settings.value.configs.any { it == selected } && apiKey(selected.id).orEmpty().trim() == key) {
        "分类配置迁移失败，原配置已保留，请重试"
    }
    // 未填完的连接也导入模型列表保存密钥，但用途保持未选择。
    legacy.withoutLegacyConnection().copy(configId = if (legacy.configured) selected.id else "")
}

private fun classificationIdentity(config: HarnessConfig): HarnessConfig = config.copy(
    id = "",
    name = "",
    baseUrl = config.baseUrl.trim().trimEnd('/').removeSuffix("/chat/completions"),
    model = config.model.trim(),
    deployment = config.deployment.trim(),
    apiVersion = config.apiVersion.trim(),
    supportsTools = false,
    supportsImage = false,
    supportsAudio = false,
    verified = false,
    verifiedAt = 0L,
)

internal fun AiSettings.withoutLegacyConnection(): AiSettings = copy(
    baseUrl = "", model = "", apiKey = "", resolvedConfig = null,
)

/** 返回一次分类的不可变连接快照，失效选择始终报错，防止转到当前聊天服务。 */
fun HarnessStore.resolveClassificationSettings(settings: AiSettings): AiSettings = synchronized(this) {
    if (!settings.enabled) return@synchronized settings.withoutLegacyConnection()
    if (settings.configId.isBlank()) throw AiSuggestionException("请先在设置中选择分类模型")
    val config = this.settings.value.configs.firstOrNull { it.id == settings.configId }
        ?: throw AiSuggestionException("分类模型已删除或不存在，请重新选择")
    if (HarnessWire.validateConfig(config) != null) {
        throw AiSuggestionException("分类模型的连接设置无效，请检查地址和模型后重试")
    }
    val key = apiKey(config.id).orEmpty()
    if (config.protocol.needsKey && key.isBlank() && !isPrivateEndpoint(config.baseUrl)) {
        throw AiSuggestionException("分类模型缺少 API Key，请重新填写")
    }
    settings.copy(
        baseUrl = config.baseUrl,
        model = config.model.ifBlank { config.deployment },
        apiKey = key,
        resolvedConfig = config,
    )
}

/** 旧版本地兼容服务常是私网 / 本机明文地址且不填 Key；按 URI 安全解析，失败按公网处理。 */
private fun parseEndpoint(baseUrl: String): Pair<String, String>? {
    val uri = runCatching { java.net.URI(baseUrl.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase().orEmpty()
    val host = uri.host?.lowercase().orEmpty()
    if (scheme.isBlank() || host.isBlank()) return null
    return scheme to host
}

private fun isPrivateHttpEndpoint(baseUrl: String): Boolean {
    val (scheme, host) = parseEndpoint(baseUrl) ?: return false
    return scheme == "http" && HarnessEndpointPolicy.isPrivateOrLoopback(host)
}

private fun isPrivateEndpoint(baseUrl: String): Boolean {
    val (scheme, host) = parseEndpoint(baseUrl) ?: return false
    return (scheme == "http" || scheme == "https") && HarnessEndpointPolicy.isPrivateOrLoopback(host)
}
