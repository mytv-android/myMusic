package com.github.mytv.music.harness

import com.github.mytv.music.data.PlaylistEntity
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.ai.AiSettings
import com.github.mytv.music.data.ai.AiWebSearchMode
import com.github.mytv.music.ui.PlaylistRecommendation
import org.junit.Assert.*
import org.junit.Test

class HarnessClassificationTest {
    private val song = Song(id = "7", source = "fake", name = "晨光")
    private val other = song.copy(id = "8")
    private val config = HarnessConfig(id = "a", baseUrl = "https://example.test/v1", model = "chat")
    private val ai = AiSettings(enabled = true, configId = config.id)

    @Test fun onlyScoutRequestsClassificationAndChatGetsOnlyStatus() {
        val name = "library.playlist.recommend"
        HarnessAgent.entries.forEach { agent ->
            assertEquals(agent == HarnessAgent.MUSIC_SCOUT, HarnessToolGateway.allowedFor(agent, false, name))
        }
        val card = HarnessRecommendation(song = song.name, playlist = "private-name", reason = "private-reason")
        val session = HarnessUiState(session = HarnessSessionData("test"), recommendation = card)
        val status = HarnessToolGateway.recommendationStatus()
        assertEquals(setOf("status"), status.keys)
        val message = HarnessChatMessage("r", "tool", text = status.toString(), toolName = name, toolCallId = "1")
        val saved = HarnessWire.json.encodeToString(HarnessSessionData.serializer(), session.session.copy(messages = listOf(message)))
        val restored = HarnessWire.json.decodeFromString(HarnessSessionData.serializer(), saved)
        val body = HarnessWire.buildBody(HarnessRequest(config, "", restored.messages.map {
            HarnessOutboundMessage(it.role, it.text, toolCallId = it.toolCallId, toolName = it.toolName)
        }, emptyList(), false)).toString()
        assertTrue(body.contains("requested"))
        assertFalse((body + saved).contains("private-"))
    }

    @Test fun grantsTrackDestinationAndSearchWithoutDisclosingPrivatePaths() {
        val endpoint = config.copy(baseUrl = "https://example.test/private-path")
        val service = ClassificationService.from(ai, endpoint)!!
        assertFalse(service.disclosure.contains("private-path"))
        assertTrue(service.disclosure.contains("example.test"))
        assertEquals(service.key, ClassificationService.from(ai, endpoint.copy(model = "alternate"))!!.key)
        assertNotEquals(service.key, ClassificationService.from(ai, config)!!.key)
        assertNotEquals(service.key, ClassificationService.from(ai.copy(webSearch = AiWebSearchMode.Tavily), endpoint)!!.key)
        assertNull(ClassificationService.from(ai, null))
        assertNull(ClassificationService.from(ai, config.copy(id = "b")))
        assertNull(ClassificationService.from(ai.copy(enabled = false), config))
        assertNull(HarnessUiState(session = HarnessSessionData("s"), configs = listOf(config)).activeConfig)
    }

    @Test fun automaticFavoriteConsumesCombinedRequestInEitherOrder() {
        for (favoriteFirst in listOf(true, false)) {
            val turn = ClassificationTurn()
            if (favoriteFirst) turn.onAutoFavorite(song.key)
            assertTrue(turn.request(song))
            assertTrue(turn.request(song))
            if (!favoriteFirst) turn.onAutoFavorite(song.key)
            assertNull(turn.manualSong())
        }
        val manual = ClassificationTurn()
        assertTrue(manual.request(song))
        assertFalse(manual.request(other))
        assertEquals(song, manual.manualSong())
    }

    @Test fun staleSongReferencesCannotBeReusedAfterSessionSwitch() {
        val registry = HarnessRegistry()
        val ref = registry.registerSong(song)
        registry.clear()
        registry.registerSong(other)
        assertNull(registry.song(ref))
        val restored = HarnessRegistry()
        restored.registerSong(other)
        assertNull(restored.song(ref))
    }

    @Test fun manualPickOnlyFromIdleManualCard() {
        val card = HarnessRecommendation(id = "r", song = song.name, manual = true)
        assertEquals(song, manualPickSong(card, busy = false, applying = false, song))
        assertNull(manualPickSong(card, busy = true, applying = false, song))
        assertNull(manualPickSong(card, busy = false, applying = true, song))
        assertNull(manualPickSong(card.copy(busy = true), busy = false, applying = false, song))
        assertNull(manualPickSong(card.copy(manual = false), busy = false, applying = false, song))
        assertNull(manualPickSong(null, busy = false, applying = false, song))
        assertNull(manualPickSong(card, busy = false, applying = false, null))
    }

    @Test fun autoClassificationRunsOnlyWithApproval() {
        // 普通收藏照常分类；自动分类只有用户授权后才启动
        assertTrue(proposalAllowsClassification(automatic = false, approved = false))
        assertTrue(proposalAllowsClassification(automatic = true, approved = true))
        assertFalse(proposalAllowsClassification(automatic = true, approved = false))
    }

    @Test fun confirmationPinsSongPlaylistBindingAndAccount() {
        val playlist = PlaylistEntity("p", "name", 1, 2, linkProvider = "fake", linkId = "remote")
        val target = PlaylistRecommendation(song, playlist, "platform", "reason", "first")
        assertTrue(target.matches(playlist, "first"))
        assertFalse(target.matches(playlist, "second"))
        assertFalse(target.matches(playlist.copy(linkId = "changed"), "first"))
        assertFalse(target.matches(playlist.copy(linkId = "", linkProvider = ""), "first"))
        assertFalse(target.matches(playlist.copy(name = "renamed"), "first"))
        assertFalse(target.matches(playlist.copy(deletedAt = 3), "first"))
        assertFalse(target.matches(null, "first"))
    }
}
