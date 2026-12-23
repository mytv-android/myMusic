package com.github.mytv.music.data.ai

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.music.data.SettingsStore
import com.github.mytv.music.data.dataStore
import com.github.mytv.music.harness.HarnessConfig
import com.github.mytv.music.harness.HarnessProtocol
import com.github.mytv.music.harness.HarnessReasoning
import com.github.mytv.music.harness.HarnessStore
import com.github.mytv.music.harness.HarnessWire
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], manifest = Config.NONE, application = Application::class)
class AiModelSettingsTest {
    private val json = Json { encodeDefaults = true }
    private val settingsKey = stringPreferencesKey("ai_settings")
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun migrationPreservesBothChoicesAndSearchPreferencesAndCanResume() {
        val fixture = Fixture()
        val chat = config("chat")
        fixture.store.saveConfig(chat, "chat-key")
        fixture.store.setActiveConfig(chat.id)
        val original = legacy()
        val migrated = fixture.store.migrateClassificationSettings(original)
        assertEquals(chat.id, fixture.store.settings.value.activeConfigId)
        assertTrue(migrated.configId.isNotBlank())
        assertTrue(migrated.configId != chat.id)
        assertEquals("model-key", fixture.store.apiKey(migrated.configId))
        assertEquals(original.copy(baseUrl = "", model = "", apiKey = "", configId = migrated.configId), migrated)
        assertEquals("", migrated.apiKey)
        assertFalse(fixture.main.getString("settings_v1", "")!!.contains("model-key"))
        assertEquals(migrated, fixture.store.migrateClassificationSettings(original))
        assertEquals(2, fixture.store.settings.value.configs.size)
    }

    @Test
    fun mergeRequiresTheSameRequestParametersAndKey() {
        val fixture = Fixture()
        val exact = config("exact").copy(name = "另一名称", supportsTools = true, verified = true, verifiedAt = 20L)
        fixture.store.saveConfig(exact, "model-key")
        assertEquals(exact.id, fixture.store.migrateClassificationSettings(legacy()).configId)
        assertEquals(1, fixture.store.settings.value.configs.size)

        val changedConnections = listOf(
            exact.copy(baseUrl = "https://other.example/v1"),
            exact.copy(model = "other-model"),
            exact.copy(maxTokens = 1024),
            exact.copy(reasoning = HarnessReasoning.HIGH),
            exact.copy(stream = true),
            exact.copy(allowLanHttp = true),
        ) + HarnessProtocol.entries.filter { it != HarnessProtocol.OPENAI_CHAT }.map { exact.copy(protocol = it) }
        changedConnections.forEach { changed ->
            val different = Fixture()
            different.store.saveConfig(changed, "model-key")
            assertTrue(changed.id != different.store.migrateClassificationSettings(legacy()).configId)
        }
        val differentKey = Fixture()
        differentKey.store.saveConfig(exact, "different-key")
        assertTrue(exact.id != differentKey.store.migrateClassificationSettings(legacy()).configId)
    }

    @Test
    fun emptyAndIncompleteLegacySettingsKeepThePurposeUnselected() {
        val fixture = Fixture()
        assertEquals(AiSettings(), fixture.store.migrateClassificationSettings(AiSettings()))
        assertTrue(fixture.store.settings.value.configs.isEmpty())
        val partial = fixture.store.migrateClassificationSettings(legacy().copy(model = ""))
        assertEquals("", partial.configId)
        assertFalse(partial.configured)
        assertEquals("model-key", fixture.store.apiKey(fixture.store.settings.value.configs.single().id))
        assertEquals("", partial.apiKey)
        assertTrue(AiSettings(configId = "missing").configured)
    }

    @Test
    fun invalidSelectionNeverFallsBackToChatAndDisabledSettingsNeedNoConnection() {
        val fixture = Fixture()
        val selected = config("classification").copy(supportsTools = false, verified = false)
        fixture.store.saveConfig(selected, "model-key")
        fixture.store.saveConfig(config("chat"), "chat-key")
        fixture.store.setActiveConfig("chat")
        val settings = AiSettings(enabled = true, configId = selected.id, webSearch = AiWebSearchMode.Native)
        val resolved = fixture.store.resolveClassificationSettings(settings)
        assertEquals(selected, resolved.resolvedConfig)
        assertEquals(selected.baseUrl, resolved.baseUrl)
        assertEquals("model-key", resolved.apiKey)
        assertEquals(AiWebSearchMode.Native, resolved.webSearch)
        fixture.store.deleteConfig(selected.id)
        val error = runCatching { fixture.store.resolveClassificationSettings(settings) }.exceptionOrNull()
        assertTrue(error is AiSuggestionException)
        assertTrue(error!!.message.orEmpty().contains("重新选择"))
        assertEquals(selected.id, settings.configId)
        assertEquals("chat", fixture.store.settings.value.activeConfigId)
        val disabled = fixture.store.resolveClassificationSettings(settings.copy(enabled = false))
        assertFalse(disabled.enabled)
        assertEquals("", disabled.apiKey)
        assertNull(disabled.resolvedConfig)
        fixture.store.deleteConfig("chat")
        assertEquals("", fixture.store.settings.value.activeConfigId)
    }

    @Test
    fun missingKeysAndUnsafeEndpointsFailWithSafeMessages() {
        val fixture = Fixture()
        fixture.store.saveConfig(config("missing-key"))
        val missing = runCatching {
            fixture.store.resolveClassificationSettings(AiSettings(enabled = true, configId = "missing-key"))
        }.exceptionOrNull()
        assertTrue(missing is AiSuggestionException)
        assertTrue(missing!!.message.orEmpty().contains("API Key"))
        fixture.store.saveConfig(config("unsafe").copy(baseUrl = "https://example.com/v1?secret=private-address"), "private-key")
        val unsafe = runCatching {
            fixture.store.resolveClassificationSettings(AiSettings(enabled = true, configId = "unsafe"))
        }.exceptionOrNull()
        assertTrue(unsafe is AiSuggestionException)
        assertFalse(unsafe!!.message.orEmpty().contains("private"))
        assertNull(unsafe.cause)
    }

    @Test
    fun failedSettingsCommitRestoresConnectionKeyAndChatSelection() {
        val fixture = Fixture()
        val original = config("saved")
        fixture.store.saveConfig(original, "original-key")
        fixture.store.setActiveConfig(original.id)
        fixture.main.failNextCommit = true
        val error = runCatching { fixture.store.saveConfig(original.copy(model = "edited"), "edited-key") }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(original, fixture.store.settings.value.configs.single())
        assertEquals("original-key", fixture.store.apiKey(original.id))
        assertEquals(original.id, fixture.store.settings.value.activeConfigId)
        assertFalse(fixture.main.getString("settings_v1", "")!!.contains("edited"))
    }

    @Test
    fun failedSecretPersistencePreservesTheOriginalKey() {
        val fixture = Fixture()
        val original = config("saved")
        fixture.store.saveConfig(original, "original-key")
        fixture.failNextSecretCommit = true
        val error = runCatching { fixture.store.saveConfig(original.copy(model = "edited"), "edited-key") }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals("original-key", fixture.store.apiKey(original.id))
        assertEquals(original, fixture.store.settings.value.configs.single())
        fixture.store.saveConfig(config("another"), "other-key")
        assertEquals("", fixture.store.settings.value.activeConfigId)
    }

    @Test
    fun ordinarySettingsReadMigratesBeforeEmittingAndClearsOnlyTheLegacyModelKey() = runTest {
        val fixture = Fixture()
        val original = legacy()
        context.dataStore.edit { it[settingsKey] = json.encodeToString(original) }
        val store = SettingsStore(context, fixture.store)
        val emitted = store.state.first().ai
        assertTrue(emitted.configId.isNotBlank())
        assertEquals(emitted, store.readAiSettings())
        val persisted = context.dataStore.data.first()[settingsKey].orEmpty()
        assertFalse(persisted.contains("model-key"))
        assertFalse(persisted.contains("tavily-key"))
        assertFalse(persisted.contains("anysearch-key"))
        assertFalse(persisted.contains("tavilyApiKey"))
        assertFalse(persisted.contains("anySearchApiKey"))
        assertTrue(fixture.secrets.values.containsAll(listOf("model-key", "tavily-key", "anysearch-key")))
        assertEquals("tavily-key", fixture.store.aiSearchKey(HarnessStore.AI_SEARCH_TAVILY))
        assertEquals("anysearch-key", fixture.store.aiSearchKey(HarnessStore.AI_SEARCH_ANYSEARCH))
        assertEquals("tavily-key", emitted.tavilyApiKey)
        assertEquals("anysearch-key", emitted.anySearchApiKey)
        assertEquals("model-key", fixture.store.resolveClassificationSettings(emitted).apiKey)
    }

    @Test
    fun migrationFailureKeepsLegacyDataAndCanBeRetriedWithoutChangingOtherSettings() = runTest {
        val fixture = Fixture()
        val original = json.encodeToString(legacy())
        context.dataStore.edit { it[settingsKey] = original }
        val store = SettingsStore(context, fixture.store)
        fixture.secretsWritable = false
        val error = runCatching { store.readAiSettings() }.exceptionOrNull()
        assertTrue(error is AiSuggestionException)
        assertEquals(original, context.dataStore.data.first()[settingsKey])
        val safe = store.state.first().ai
        assertEquals("", safe.apiKey)
        assertEquals("", safe.tavilyApiKey)
        assertEquals("", safe.anySearchApiKey)
        assertFalse(safe.configured)
        assertTrue(safe.autoClassifyOnFavorite)
        fixture.secretsWritable = true
        assertTrue(store.readAiSettings().configId.isNotBlank())
    }

    @Test
    fun savingAResolvedSnapshotKeepsModelKeyOutOfSettingsAndKeepsSearchCredentials() = runTest {
        val fixture = Fixture()
        context.dataStore.edit { it[settingsKey] = json.encodeToString(legacy()) }
        val store = SettingsStore(context, fixture.store)
        val migrated = store.readAiSettings()
        store.saveAiSettings(fixture.store.resolveClassificationSettings(migrated))
        assertEquals(migrated, store.readAiSettings())
        val persisted = context.dataStore.data.first()[settingsKey].orEmpty()
        assertFalse(persisted.contains("model-key"))
        assertFalse(persisted.contains("tavily-key"))
        assertFalse(persisted.contains("anysearch-key"))
        assertEquals("model-key", fixture.store.apiKey(migrated.configId))
        assertTrue(fixture.secrets.values.containsAll(listOf("tavily-key", "anysearch-key")))
    }

    @Test
    fun inlineSearchKeysMigrateEvenWithoutLegacyConnection() = runTest {
        val fixture = Fixture()
        val original = AiSettings(
            enabled = true,
            autoClassifyOnFavorite = true,
            webSearch = AiWebSearchMode.AnySearch,
            tavilyApiKey = "tavily-key",
            anySearchApiKey = "anysearch-key",
        )
        context.dataStore.edit { it[settingsKey] = json.encodeToString(original) }
        val store = SettingsStore(context, fixture.store)
        val emitted = store.state.first().ai
        assertEquals("", emitted.configId)
        assertEquals("tavily-key", emitted.tavilyApiKey)
        assertEquals("anysearch-key", emitted.anySearchApiKey)
        assertTrue(emitted.autoClassifyOnFavorite)
        val persisted = context.dataStore.data.first()[settingsKey].orEmpty()
        assertFalse(persisted.contains("tavily-key"))
        assertFalse(persisted.contains("anysearch-key"))
        assertFalse(persisted.contains("tavilyApiKey"))
        assertFalse(persisted.contains("anySearchApiKey"))
        assertEquals("tavily-key", store.readAiSettings().tavilyApiKey)
        assertEquals("anysearch-key", fixture.store.aiSearchKey(HarnessStore.AI_SEARCH_ANYSEARCH))
    }

    @Test
    fun clearingSearchKeysRemovesSecretsAndNeverWritesThemToDataStore() = runTest {
        val fixture = Fixture()
        context.dataStore.edit { it[settingsKey] = json.encodeToString(AiSettings()) }
        val store = SettingsStore(context, fixture.store)
        store.saveAiSettings(AiSettings(enabled = true, tavilyApiKey = "tavily-key", anySearchApiKey = "anysearch-key"))
        assertEquals("tavily-key", fixture.secrets["ai_search_tavily"])
        assertEquals("anysearch-key", fixture.secrets["ai_search_anysearch"])
        store.saveAiSettings(AiSettings(enabled = true))
        assertFalse(fixture.secrets.containsKey("ai_search_tavily"))
        assertFalse(fixture.secrets.containsKey("ai_search_anysearch"))
        val read = store.readAiSettings()
        assertEquals("", read.tavilyApiKey)
        assertEquals("", read.anySearchApiKey)
        val persisted = context.dataStore.data.first()[settingsKey].orEmpty()
        assertFalse(persisted.contains("tavily-key"))
        assertFalse(persisted.contains("anysearch-key"))
    }

    @Test
    fun failedSearchKeySaveKeepsOldSettingsAndSecretsAndCanRetry() = runTest {
        val fixture = Fixture()
        context.dataStore.edit { it[settingsKey] = json.encodeToString(AiSettings()) }
        val store = SettingsStore(context, fixture.store)
        store.saveAiSettings(AiSettings(enabled = true, tavilyApiKey = "tavily-key", anySearchApiKey = "anysearch-key"))
        val before = context.dataStore.data.first()[settingsKey]
        fixture.failNextSecretCommit = true
        val error = runCatching {
            store.saveAiSettings(AiSettings(enabled = true, tavilyApiKey = "new-tavily", anySearchApiKey = "anysearch-key"))
        }.exceptionOrNull()
        assertTrue(error is AiSuggestionException)
        assertEquals(before, context.dataStore.data.first()[settingsKey])
        assertEquals("tavily-key", fixture.secrets["ai_search_tavily"])
        assertEquals("anysearch-key", fixture.secrets["ai_search_anysearch"])
        assertEquals("tavily-key", store.readAiSettings().tavilyApiKey)
        store.saveAiSettings(AiSettings(enabled = true, tavilyApiKey = "new-tavily", anySearchApiKey = "anysearch-key"))
        assertEquals("new-tavily", store.readAiSettings().tavilyApiKey)
        assertEquals("anysearch-key", store.readAiSettings().anySearchApiKey)
    }

    @Test
    fun legacyPrivateHttpWithoutKeyMigratesAndResolves() {
        val fixture = Fixture()
        val original = legacy().copy(
            baseUrl = "http://192.168.1.5:8000/v1/chat/completions",
            apiKey = "",
        )
        val migrated = fixture.store.migrateClassificationSettings(original)
        val config = fixture.store.settings.value.configs.single()
        assertEquals("http://192.168.1.5:8000/v1", config.baseUrl)
        assertTrue(config.allowLanHttp)
        assertNull(HarnessWire.validateConfig(config))
        val resolved = fixture.store.resolveClassificationSettings(AiSettings(enabled = true, configId = migrated.configId))
        assertEquals("", resolved.apiKey)
        assertEquals(config, resolved.resolvedConfig)
    }

    @Test
    fun failedSecretDeleteKeepsConfigAndKeyAndRetryCanDelete() {
        val fixture = Fixture()
        val saved = config("saved")
        fixture.store.saveConfig(saved, "saved-key")
        fixture.store.setActiveConfig(saved.id)
        fixture.failNextSecretCommit = true
        val error = runCatching { fixture.store.deleteConfig(saved.id) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals("saved-key", fixture.store.apiKey(saved.id))
        assertEquals(saved, fixture.store.settings.value.configs.single())
        assertEquals(saved.id, fixture.store.settings.value.activeConfigId)
        fixture.store.deleteConfig(saved.id)
        assertNull(fixture.store.apiKey(saved.id))
        assertTrue(fixture.store.settings.value.configs.isEmpty())
        assertEquals("", fixture.store.settings.value.activeConfigId)
    }

    @Test
    fun migrationAndSaveUseTheSameDataStoreTransactionQueue() = runTest {
        val fixture = Fixture()
        fixture.store.saveConfig(config("chosen"), "chosen-key")
        context.dataStore.edit { it[settingsKey] = json.encodeToString(legacy()) }
        val store = SettingsStore(context, fixture.store)
        val migrating = async { store.readAiSettings() }
        val saving = async { store.saveAiSettings(AiSettings(enabled = true, configId = "chosen")) }
        migrating.await()
        saving.await()
        assertEquals("chosen", store.readAiSettings().configId)
    }

    @Test
    fun savingDuringFailedMigrationPreservesTheLegacyOriginal() = runTest {
        val fixture = Fixture()
        val original = json.encodeToString(legacy())
        context.dataStore.edit { it[settingsKey] = original }
        fixture.secretsWritable = false
        val store = SettingsStore(context, fixture.store)
        assertTrue(runCatching { store.saveAiSettings(AiSettings(enabled = false)) }.isFailure)
        assertEquals(original, context.dataStore.data.first()[settingsKey])
    }

    private fun legacy() = AiSettings(
        enabled = true,
        baseUrl = "https://classify.example/v1/chat/completions/",
        model = "test-model",
        apiKey = "model-key",
        promptTemplate = "按年代分类",
        autoClassifyOnFavorite = true,
        webSearch = AiWebSearchMode.AnySearch,
        tavilyApiKey = "tavily-key",
        anySearchApiKey = "anysearch-key",
    )

    private fun config(id: String) = HarnessConfig(
        id, baseUrl = "https://classify.example/v1", model = "test-model",
        stream = false, maxTokens = 0,
    )

    private inner class Fixture {
        private val prefix = UUID.randomUUID().toString()
        val main = FailingPreferences(context.getSharedPreferences("${prefix}_main", Context.MODE_PRIVATE))
        val secrets = mutableMapOf<String, String>()
        var failNextSecretCommit = false
        var secretsWritable = true
        val store = HarnessStore(
            main,
            context.getSharedPreferences("${prefix}_sessions", Context.MODE_PRIVATE),
            context.getSharedPreferences("${prefix}_browse", Context.MODE_PRIVATE),
            { secrets[it] },
            { name, value -> secrets[name] = value },
            { secrets.remove(it) },
            {
                val success = secretsWritable && !failNextSecretCommit
                failNextSecretCommit = false
                success
            },
        )
    }

    private class FailingPreferences(private val delegate: SharedPreferences) : SharedPreferences by delegate {
        var failNextCommit = false
        override fun edit(): SharedPreferences.Editor {
            val editor = delegate.edit()
            return object : SharedPreferences.Editor by editor {
                override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
                    editor.putString(key, value)
                }
                override fun commit(): Boolean {
                    val committed = editor.commit()
                    if (!failNextCommit) return committed
                    failNextCommit = false
                    return false
                }
            }
        }
    }
}
