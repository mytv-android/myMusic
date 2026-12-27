package com.github.mytv.music.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.github.mytv.music.data.transfer.TransferReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsBackupException(message: String) : Exception(message)

/** 一份解析好的设置备份：带类型的 DataStore 键和值，写回时逐项落进 `mymusic`。 */
data class SettingsBackupData(
    val entries: List<Pair<Preferences.Key<*>, Any>>,
    val exportedAt: Long,
)

/**
 * 设置备份文件（设置 › 存储 › 设置备份）：把 `mymusic` 这个 DataStore 里的全部设置原样导成 JSON，导入时整份覆盖。
 * 同步令牌、WebDAV 密码、AI 搜索密钥走 [com.github.mytv.music.data.sync.SecretStore] 的 Keystore 加密，不进这里。
 */
object SettingsBackup {
    const val APP = "myMusic"
    const val KIND = "settings"
    const val VERSION = 1
    const val MIME = "application/json"

    /** 读备份文件的上限：设置都是短值，超过这个数多半不是设置备份。 */
    const val MAX_BYTES = 4 * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = true }

    fun fileName(now: Long = System.currentTimeMillis()): String =
        "myMusic-settings-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))}.json"

    fun encode(preferences: Preferences, exportedAt: Long = System.currentTimeMillis()): String {
        val settings = buildJsonObject {
            preferences.asMap().forEach { (key, value) ->
                val (type, encoded) = encodeValue(value) ?: return@forEach
                put(key.name, buildJsonObject {
                    put("type", type)
                    put("value", encoded)
                })
            }
        }
        return buildJsonObject {
            put("app", APP)
            put("kind", KIND)
            put("version", VERSION)
            put("exported_at", exportedAt)
            put("settings", settings)
        }.toString()
    }

    /** 解析并校验备份文件；格式不对或来自更新版本时抛 [SettingsBackupException]，消息可直接展示给用户。 */
    fun decode(raw: String): SettingsBackupData {
        val text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) throw SettingsBackupException("备份文件是空的")
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: throw SettingsBackupException("不是有效的 myMusic 设置备份文件")
        if (root.string("app") != APP || root.string("kind") != KIND) {
            throw SettingsBackupException("不是有效的 myMusic 设置备份文件")
        }
        val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: 0
        if (version <= 0) throw SettingsBackupException("不是有效的 myMusic 设置备份文件")
        if (version > VERSION) throw SettingsBackupException("备份文件来自更新版本的 myMusic，无法导入")
        val settings = root["settings"] as? JsonObject ?: throw SettingsBackupException("备份文件里没有设置内容")
        val entries = ArrayList<Pair<Preferences.Key<*>, Any>>(settings.size)
        for ((name, element) in settings) {
            if (name.isBlank()) continue
            val item = element as? JsonObject ?: continue
            val type = (item["type"] as? JsonPrimitive)?.contentOrNull ?: continue
            val value = item["value"] ?: continue
            entries += decodeValue(name, type, value) ?: continue
        }
        if (entries.isEmpty()) throw SettingsBackupException("备份文件里没有可恢复的设置")
        return SettingsBackupData(entries, (root["exported_at"] as? JsonPrimitive)?.longOrNull ?: 0L)
    }

    private fun encodeValue(value: Any): Pair<String, JsonElement>? = when (value) {
        is Boolean -> "boolean" to JsonPrimitive(value)
        is Int -> "int" to JsonPrimitive(value)
        is Long -> "long" to JsonPrimitive(value)
        is Float -> if (value.isFinite()) "float" to JsonPrimitive(value) else null
        is Double -> if (value.isFinite()) "double" to JsonPrimitive(value) else null
        is String -> "string" to JsonPrimitive(value)
        is Set<*> -> "string_set" to buildJsonArray {
            value.filterIsInstance<String>().forEach { add(JsonPrimitive(it)) }
        }
        is ByteArray -> "bytes" to JsonPrimitive(Base64.encodeToString(value, Base64.NO_WRAP))
        else -> null
    }

    private fun decodeValue(name: String, type: String, value: JsonElement): Pair<Preferences.Key<*>, Any>? {
        val primitive = value as? JsonPrimitive
        return when (type) {
            "boolean" -> kotlin.Pair(booleanPreferencesKey(name), primitive?.booleanOrNull ?: return null)
            "int" -> kotlin.Pair(intPreferencesKey(name), primitive?.intOrNull ?: return null)
            "long" -> kotlin.Pair(longPreferencesKey(name), primitive?.longOrNull ?: return null)
            "float" -> kotlin.Pair(floatPreferencesKey(name), primitive?.floatOrNull?.takeIf { it.isFinite() } ?: return null)
            "double" -> kotlin.Pair(doublePreferencesKey(name), primitive?.doubleOrNull?.takeIf { it.isFinite() } ?: return null)
            "string" -> {
                if (primitive == null || !primitive.isString) return null
                kotlin.Pair(stringPreferencesKey(name), primitive.content as Any)
            }
            "string_set" -> {
                val array = value as? JsonArray ?: return null
                val set: Set<String> = array.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.toSet()
                kotlin.Pair(stringSetPreferencesKey(name), set as Any)
            }
            "bytes" -> {
                if (primitive == null || !primitive.isString) return null
                val bytes = runCatching { Base64.decode(primitive.content, Base64.NO_WRAP) }.getOrNull() ?: return null
                kotlin.Pair(byteArrayPreferencesKey(name), bytes as Any)
            }
            else -> null
        }
    }

    /** 把备份写到系统文件选择器返回的地址；磁盘 I/O 固定在 IO 线程。 */
    suspend fun writeTo(context: Context, uri: Uri, text: String) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: error("无法写入所选文件")
    }

    /** 从系统文件选择器返回的地址读备份文本；超过 [MAX_BYTES] 视为不是设置备份。 */
    suspend fun readFrom(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
        val bytes = input.use { TransferReader.readBounded(it, MAX_BYTES.toLong()) }
            ?: error("文件太大，不像是设置备份")
        bytes.toString(Charsets.UTF_8)
    }

    private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
}
