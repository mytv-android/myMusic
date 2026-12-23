package com.github.mytv.music.ui

import com.github.mytv.music.data.FavoriteSyncMode
import com.github.mytv.music.data.FavoriteSyncPreference
import com.github.mytv.music.data.ai.AiSettings
import com.github.mytv.music.data.favoriteClassificationAllowed
import com.github.mytv.music.data.favoriteClassificationExcluded
import com.github.mytv.music.data.favoriteCredentialFingerprint
import com.github.mytv.music.harness.HarnessConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiClassificationPolicyTest {
    private val cookie = "auth=fake-account"
    private val config = HarnessConfig(id = "cfg_1", baseUrl = "https://example.test/v1", model = "chat")

    @Test
    fun aiEntryRequiresEnabledAndUsableModel() {
        val enabled = AiSettings(enabled = true, configId = config.id)
        assertTrue(aiRecommendationAvailable(enabled, listOf(config)))
        assertFalse(aiRecommendationAvailable(enabled.copy(enabled = false), listOf(config)))
        assertFalse(aiRecommendationAvailable(enabled, emptyList()))
        assertFalse(aiRecommendationAvailable(enabled.copy(configId = "deleted"), listOf(config)))
        // 旧式连接：configId 为空但地址和模型都填了
        assertTrue(aiRecommendationAvailable(AiSettings(enabled = true, baseUrl = "https://example.test/v1", model = "chat"), emptyList()))
        assertFalse(aiRecommendationAvailable(AiSettings(enabled = true, baseUrl = "https://example.test/v1"), emptyList()))
        assertFalse(aiRecommendationAvailable(AiSettings(enabled = true, model = "chat"), listOf(config)))
        // 没有选分类模型，也有没旧式连接时不显示
        assertFalse(aiRecommendationAvailable(AiSettings(enabled = true), listOf(config)))
    }

    @Test
    fun favoriteSyncOffOrLocalOnlySkipsAutoClassification() {
        assertFalse(favoriteClassificationAllowed(false, FavoriteSyncPreference()))
        assertFalse(favoriteClassificationAllowed(true, FavoriteSyncPreference(FavoriteSyncMode.LocalOnly)))
        assertTrue(favoriteClassificationAllowed(true, FavoriteSyncPreference()))
        assertTrue(favoriteClassificationAllowed(true, FavoriteSyncPreference(FavoriteSyncMode.Playlist, "target")))
    }

    @Test
    fun playlistFavoriteSyncTargetIsExcludedFromClassification() {
        val matched = FavoriteSyncPreference(
            mode = FavoriteSyncMode.Playlist,
            playlistId = "target",
            credentialFingerprint = favoriteCredentialFingerprint(cookie),
        )
        assertEquals(setOf("target"), favoriteClassificationExcluded(true, matched, cookie))
        assertEquals(emptySet<String>(), favoriteClassificationExcluded(false, matched, cookie))
        assertEquals(emptySet<String>(), favoriteClassificationExcluded(true, matched, "auth=other"))
        assertEquals(emptySet<String>(), favoriteClassificationExcluded(true, matched.copy(playlistId = ""), cookie))
        assertEquals(emptySet<String>(), favoriteClassificationExcluded(true, FavoriteSyncPreference(), cookie))
        assertEquals(emptySet<String>(), favoriteClassificationExcluded(true, FavoriteSyncPreference(FavoriteSyncMode.LocalOnly), cookie))
    }
}
