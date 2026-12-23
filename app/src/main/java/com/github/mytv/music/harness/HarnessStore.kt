package com.github.mytv.music.harness

import android.content.Context
import android.content.SharedPreferences
import com.github.mytv.music.data.sync.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.UUID

/**
 * myHarness 的本机存储。模型配置、权限和会话分别放在独立的 SharedPreferences 里，都已从备份 / 设备迁移排除；
 * API Key 单独放现有 SecretStore（Android Keystore + AES-GCM）。可选浏览记录默认关闭、不进同步。
 */
class HarnessStore internal constructor(
    private val main: SharedPreferences,
    private val sessionsPrefs: SharedPreferences,
    private val browsePrefs: SharedPreferences,
    private val readSecret: (String) -> String?,
    private val writeSecret: (String, String) -> Unit,
    private val removeSecret: (String) -> Unit,
    private val persistSecrets: () -> Boolean,
) {
    constructor(context: Context, secretStore: SecretStore) : this(
        context.applicationContext.getSharedPreferences(PREFS_MAIN, Context.MODE_PRIVATE),
        context.applicationContext.getSharedPreferences(PREFS_SESSIONS, Context.MODE_PRIVATE),
        context.applicationContext.getSharedPreferences(PREFS_BROWSE, Context.MODE_PRIVATE),
        secretStore::secret,
        { name, value -> secretStore.saveSecret(name, value) },
        secretStore::removeSecret,
        // SecretStore 用 apply 写入，同一文件的 commit 等待先前写入落盘后才允许清理旧副本。
        { context.applicationContext.getSharedPreferences("mymusic_secrets", Context.MODE_PRIVATE).edit().commit() },
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val sessionsSerializer = ListSerializer(HarnessSessionData.serializer())
    private val browseSerializer = ListSerializer(HarnessBrowseEvent.serializer())

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<HarnessStoredSettings> = _settings.asStateFlow()

    private val _sessions = MutableStateFlow(readSessions())
    val sessions: StateFlow<List<HarnessSessionData>> = _sessions.asStateFlow()

    private fun readSettings(): HarnessStoredSettings {
        val raw = main.getString(KEY_SETTINGS, null)
        if (!raw.isNullOrBlank()) {
            runCatching { decodeHarnessSettings(raw, json) }
                .onSuccess { return it }
        }
        return HarnessStoredSettings()
    }

    private fun writeSettings(value: HarnessStoredSettings) {
        val previous = main.getString(KEY_SETTINGS, null)
        if (!previous.isNullOrBlank()) {
            check(runCatching { decodeHarnessSettings(previous, json) }.isSuccess) { "原模型设置无法读取，请先恢复配置" }
        }
        val encoded = json.encodeToString(HarnessStoredSettings.serializer(), value)
        val committed = main.edit().putString(KEY_SETTINGS, encoded).commit()
        if (!committed || readSettings() != value) {
            // commit 失败仍可能改了内存值，回滚磁盘和当前进程的可见内容。
            check(main.edit().putString(KEY_SETTINGS, previous).commit()) { "模型设置恢复失败，请重试" }
            throw IllegalStateException("模型设置保存失败，请重试")
        }
        _settings.value = value
    }

    @Synchronized
    fun updateSettings(transform: (HarnessStoredSettings) -> HarnessStoredSettings) {
        writeSettings(transform(_settings.value))
    }

    /** 保存连接与可选的新密钥，只有 setActiveConfig 会改变聊天选择。 */
    @Synchronized
    fun saveConfig(config: HarnessConfig, apiKeyInput: String? = null) {
        require(config.id.isNotBlank()) { "模型配置编号不能为空" }
        val current = _settings.value
        val previousKey = apiKey(config.id)
        try {
            if (apiKeyInput != null) saveApiKey(config.id, apiKeyInput)
            val configs = if (current.configs.any { it.id == config.id }) {
                current.configs.map { if (it.id == config.id) config else it }
            } else {
                current.configs + config
            }
            writeSettings(current.copy(configs = configs))
        } catch (_: Exception) {
            // 设置提交失败时恢复旧密钥，已有连接不得变成新旧参数混搭。
            if (apiKeyInput != null) restoreApiKey(config.id, previousKey)
            throw IllegalStateException("模型设置保存失败，原配置已保留，请重试")
        }
    }

    @Synchronized
    fun deleteConfig(id: String) {
        updateSettings { current ->
            current.copy(
                configs = current.configs.filterNot { it.id == id },
                activeConfigId = if (current.activeConfigId == id) "" else current.activeConfigId,
            )
        }
        removeSecret(secretName(id))
        persistSecrets()
    }

    fun setActiveConfig(id: String) {
        updateSettings { current ->
            require(id.isBlank() || current.configs.any { it.id == id }) { "模型配置已不存在，请重新选择" }
            current.copy(activeConfigId = id)
        }
    }

    fun setPermissions(permissions: HarnessPermissions) {
        updateSettings { it.copy(permissions = permissions) }
        if (!permissions.browseRecordEnabled) clearBrowseEvents()
    }

    @Synchronized
    fun apiKey(id: String): String? = readSecret(secretName(id))

    @Synchronized
    fun saveApiKey(id: String, key: String) {
        val previous = apiKey(id)
        try {
            if (key.isBlank()) removeSecret(secretName(id)) else writeSecret(secretName(id), key)
            check(persistSecrets() && apiKey(id).orEmpty() == key.ifBlank { "" })
        } catch (_: Exception) {
            restoreApiKey(id, previous)
            throw IllegalStateException("模型密钥保存失败，请重试")
        }
    }

    private fun restoreApiKey(id: String, key: String?) {
        if (key == null) removeSecret(secretName(id)) else writeSecret(secretName(id), key)
        check(persistSecrets() && apiKey(id) == key) { "模型密钥恢复失败，请重新填写密钥" }
    }

    private fun secretName(id: String) = "harness_key_$id"

    // ---------- 会话 ----------

    private fun readSessions(): List<HarnessSessionData> {
        val raw = sessionsPrefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        return runCatching { json.decodeFromString(sessionsSerializer, raw) }.getOrDefault(emptyList())
    }

    fun saveSessions(sessions: List<HarnessSessionData>) {
        val capped = sessions.sortedByDescending { it.updatedAt }.take(MAX_SESSIONS)
        sessionsPrefs.edit().putString(KEY_SESSIONS, json.encodeToString(sessionsSerializer, capped)).apply()
        _sessions.value = capped
    }

    fun lastSessionId(): String = main.getString(KEY_LAST_SESSION, "").orEmpty()

    @Synchronized
    fun setLastSessionId(id: String) {
        main.edit().putString(KEY_LAST_SESSION, id).apply()
        _settings.value = _settings.value.copy(lastSessionId = id)
    }

    fun newSession(): HarnessSessionData = HarnessSessionData(
        id = "s_" + UUID.randomUUID().toString().take(12),
        title = "新对话",
        createdAt = System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis(),
    )

    // ---------- 可选浏览记录 ----------

    private fun parseBrowse(): List<HarnessBrowseEvent> {
        val raw = browsePrefs.getString(KEY_BROWSE_EVENTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString(browseSerializer, raw) }.getOrDefault(emptyList())
    }

    private fun writeBrowse(events: List<HarnessBrowseEvent>) {
        browsePrefs.edit().putString(KEY_BROWSE_EVENTS, json.encodeToString(browseSerializer, events)).apply()
    }

    /** 记录一次页面浏览；只有用户显式开启后才写，保留 90 天，不记滚动 / 点击 / 输入。 */
    fun recordBrowse(page: String, source: String = "") {
        if (!_settings.value.permissions.browseRecordEnabled) return
        val cutoff = System.currentTimeMillis() - BROWSE_RETENTION_MS
        val events = parseBrowse().filter { it.at >= cutoff }
        val next = events + HarnessBrowseEvent(at = System.currentTimeMillis(), page = page.take(48), source = source.take(48))
        writeBrowse(next.takeLast(MAX_BROWSE_EVENTS))
    }

    fun browseEvents(from: Long, to: Long): List<HarnessBrowseEvent> {
        if (!_settings.value.permissions.browseRecordEnabled) return emptyList()
        return parseBrowse().filter { it.at in from..to }
    }

    fun clearBrowseEvents() {
        browsePrefs.edit().remove(KEY_BROWSE_EVENTS).apply()
    }

    private companion object {
        const val PREFS_MAIN = "mymusic_harness"
        const val PREFS_SESSIONS = "mymusic_harness_sessions"
        const val PREFS_BROWSE = "mymusic_harness_browse"
        const val KEY_SETTINGS = "settings_v1"
        const val KEY_SESSIONS = "sessions_v1"
        const val KEY_LAST_SESSION = "last_session"
        const val KEY_BROWSE_EVENTS = "events_v1"
        const val MAX_SESSIONS = 10
        const val MAX_BROWSE_EVENTS = 5000
        const val BROWSE_RETENTION_MS = 90L * 24 * 3600 * 1000
    }
}

/** 旧版的播放控制 / 队列预览开关迁移到临时歌单流程；新字段存在时以新字段为准。 */
internal fun decodeHarnessSettings(raw: String, json: Json): HarnessStoredSettings {
    val settings = json.decodeFromString(HarnessStoredSettings.serializer(), raw)
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return settings
    val permissions = root["permissions"] as? JsonObject ?: return settings
    val playbackRecovery = (permissions["playbackRecovery"] as? JsonPrimitive)?.booleanOrNull
        ?: (permissions["playbackControl"] as? JsonPrimitive)?.booleanOrNull
        ?: settings.permissions.playbackRecovery
    val temporaryPlaylists = (permissions["temporaryPlaylists"] as? JsonPrimitive)?.booleanOrNull
        ?: (permissions["queuePreview"] as? JsonPrimitive)?.booleanOrNull
        ?: settings.permissions.temporaryPlaylists
    return settings.copy(
        permissions = settings.permissions.copy(
            playbackRecovery = playbackRecovery,
            temporaryPlaylists = temporaryPlaylists,
        ),
    )
}
