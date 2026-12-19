package com.github.mytv.music

import com.github.mytv.music.aggregate.AggregationSettings
import com.github.mytv.music.data.CrossfadeMode
import com.github.mytv.music.data.LyricsBackgroundMode
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.SyncAccountEntity
import com.github.mytv.music.data.sync.PanelOption
import com.github.mytv.music.data.sync.PanelSetting
import com.github.mytv.music.data.sync.PanelSettingKind
import com.github.mytv.music.data.sync.PanelSettingResult
import com.github.mytv.music.data.sync.PanelSettingsCatalog
import com.github.mytv.music.data.sync.SyncUiState
import com.github.mytv.music.playback.EqualizerAvailability
import com.github.mytv.music.playback.EqualizerBand
import com.github.mytv.music.playback.EqualizerUiState
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.settings.PanelSettingsState
import com.github.mytv.music.ui.settings.panelSettingsCatalog
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 手机面板「全部设置」的目录：通用校验，以及应用里那份目录能不能读回、校验住。 */
class PanelSettingsCatalogTest {
    private val providers = listOf(
        ProviderInfo(id = "netease", name = "网易云音乐", search = true),
        ProviderInfo(id = "qq", name = "QQ 音乐", search = true),
        ProviderInfo(id = "bilibili", name = "哔哩哔哩", search = false),
    )

    private val bands = listOf(60, 230, 910, 3600, 14000).mapIndexed { index, freq ->
        EqualizerBand(band = index, freqHz = freq, levelDb = if (index == 1) 2.5f else 0f, minDb = -15f, maxDb = 15f)
    }

    private fun state(
        ui: MusicUiState = MusicUiState(providers = providers, providerId = "netease"),
        tv: Boolean = true,
        sdk: Int = 34,
        sync: SyncUiState = SyncUiState(account = SyncAccountEntity(provider = "gist")),
    ) = PanelSettingsState(
        ui = ui,
        equalizer = EqualizerUiState(availability = EqualizerAvailability.Available, bands = bands),
        sync = sync,
        tv = tv,
        lxAvailable = true,
        sdk = sdk,
    )

    // ---------- 通用模型 ----------

    @Test
    fun idsMustBeUnique() {
        val item = PanelSetting<Unit, Unit>("a", "外观", "", "减少动画", PanelSettingKind.Switch, { null }, { _, _ -> })
        try {
            PanelSettingsCatalog(listOf(item, item))
            fail("重复 id 应该直接报错")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun valuesAreNormalizedPerKind() {
        fun setting(kind: PanelSettingKind) = PanelSetting<Unit, Unit>("x", "s", "g", "t", kind, { null }, { _, _ -> })
        val switch = setting(PanelSettingKind.Switch)
        assertEquals(JsonPrimitive(true), switch.normalize(JsonPrimitive(true)))
        assertNull("字符串 true 不算开关值", switch.normalize(JsonPrimitive("true")))
        assertNull(switch.normalize(JsonNull))
        assertNull(switch.normalize(null))

        val choice = setting(PanelSettingKind.Choice(listOf(PanelOption("a", "甲"), PanelOption("b", "乙"))))
        assertEquals(JsonPrimitive("b"), choice.normalize(JsonPrimitive("b")))
        assertNull(choice.normalize(JsonPrimitive("c")))
        assertNull("数字不能冒充选项", choice.normalize(JsonPrimitive(1)))
        assertEquals("乙", choice.display(JsonPrimitive("b")))

        val slider = setting(PanelSettingKind.Slider(-15.0, 15.0, 0.5, unit = " dB", decimals = 1))
        assertEquals(JsonPrimitive(2.5), slider.normalize(JsonPrimitive(2.5)))
        assertNull("不在步长上", slider.normalize(JsonPrimitive(2.3)))
        assertNull("超出范围", slider.normalize(JsonPrimitive(15.5)))
        assertNull(slider.normalize(JsonPrimitive("2.5")))
        assertNull(slider.normalize(JsonPrimitive(Double.NaN)))
        assertEquals("-3.0 dB", slider.display(JsonPrimitive(-3.0)))

        val whole = setting(PanelSettingKind.Slider(0.0, 100.0, 1.0, unit = "%", minLabel = "静音"))
        assertEquals("整数滑块回整数", JsonPrimitive(40L), whole.normalize(JsonPrimitive(40.0)))
        assertEquals("静音", whole.display(JsonPrimitive(0)))
        assertEquals("40%", whole.display(JsonPrimitive(40)))

        val text = setting(PanelSettingKind.Text(maxLength = 4))
        assertEquals(JsonPrimitive("客厅"), text.normalize(JsonPrimitive("  客厅 ")))
        assertNull(text.normalize(JsonPrimitive("太长了的名字")))
        assertNull(text.normalize(JsonPrimitive("a\nb")))
        assertNull(text.normalize(JsonPrimitive(3)))
    }

    @Test
    fun writeChecksIdValueAndVisibility() {
        val written = mutableMapOf<String, JsonPrimitive>()
        val catalog = PanelSettingsCatalog(
            listOf(
                PanelSetting<Boolean, MutableMap<String, JsonPrimitive>>(
                    "fade", "播放与换源", "切歌过渡", "切歌过渡", PanelSettingKind.Switch, { JsonPrimitive(it) },
                    { target, value -> target["fade"] = value },
                ),
                PanelSetting<Boolean, MutableMap<String, JsonPrimitive>>(
                    "seconds", "播放与换源", "过渡时长", "交叉淡化时长", PanelSettingKind.Slider(1.0, 12.0, 1.0, unit = " 秒"),
                    { JsonPrimitive(6) }, { target, value -> target["seconds"] = value }, visible = { it },
                ),
            ),
        )
        assertEquals(PanelSettingResult.Unknown, catalog.write(true, written, "nope", JsonPrimitive(true)))
        assertEquals(PanelSettingResult.Invalid, catalog.write(true, written, "seconds", JsonPrimitive(13)))
        assertEquals(PanelSettingResult.Hidden, catalog.write(false, written, "seconds", JsonPrimitive(8)))
        assertTrue("没通过的一个都不写", written.isEmpty())
        val ok = catalog.write(true, written, "seconds", JsonPrimitive(8))
        assertEquals(PanelSettingResult.Ok("交叉淡化时长", JsonPrimitive(8L), "8 秒"), ok)
        assertEquals(JsonPrimitive(8L), written["seconds"])

        // 看不见的项不出现在 JSON 里
        val hidden = catalog.toJson(false)["sections"]!!.jsonArray.single().jsonObject["groups"]!!.jsonArray
        assertEquals(1, hidden.size)
    }

    // ---------- 应用里的目录 ----------

    @Test
    fun appCatalogHasUniqueIdsInEveryShape() {
        // 目录构造时就查重；各种状态下都建一遍，动态项（平台、频段）也不能撞
        panelSettingsCatalog(state())
        panelSettingsCatalog(state(tv = false, sdk = 23, sync = SyncUiState()))
        panelSettingsCatalog(PanelSettingsState(sdk = 34))
    }

    @Test
    fun everyVisibleValueReadsBackThroughItsOwnValidator() {
        val current = state(
            ui = MusicUiState(
                providers = providers,
                providerId = "qq",
                crossfadeEnabled = true,
                crossfadeMode = CrossfadeMode.Fade,
                lyricsBackground = LyricsBackgroundMode.Reactive,
                rhythmOffsetMs = 20,
                playerVolume = 0,
                aggregation = AggregationSettings(playbackMode = com.github.mytv.music.aggregate.PlaybackMode.Pinned, pinnedProvider = "qq"),
            ),
        )
        val catalog = panelSettingsCatalog(current)
        val visible = catalog.items.filter { it.visible(current) }
        assertTrue(visible.size > 60)
        visible.forEach { item ->
            val value = item.read(current)
            assertNotNull("${item.id} 读不到值", value)
            assertEquals("${item.id} 读出来的值自己的校验不认", value, item.normalize(value))
            assertTrue("${item.id} 行尾没有值", item.display(value).isNotBlank())
        }
        fun display(id: String) = catalog[id]!!.let { it.display(it.read(current)) }
        assertEquals("静音", display("playback.volume"))
        assertEquals("画面晚 20 毫秒", display("player.rhythmOffset"))
        assertEquals("QQ 音乐", display("playback.pinned"))
        assertEquals("跟随 Wi-Fi", display("playback.qualityMobile"))
        assertEquals("+2.5 dB", display("eq.band.1"))
        assertEquals("230 Hz", catalog["eq.band.1"]!!.title)
        assertEquals("14 kHz", catalog["eq.band.4"]!!.title)
        assertEquals("修改后自动同步", catalog["sync.autoSync"]!!.title)
    }

    @Test
    fun visibilityFollowsTheSettingsPage() {
        val tv = state()
        val phone = state(tv = false)
        val catalog = panelSettingsCatalog(tv)
        fun visible(id: String, s: PanelSettingsState) = catalog[id]!!.visible(s)
        assertFalse("电视固定深色，没有主题", visible("appearance.theme", tv))
        assertTrue(visible("appearance.theme", phone))
        assertTrue(visible("tv.backgroundPlay", tv))
        assertFalse(visible("tv.backgroundPlay", phone))
        assertFalse("没开切歌过渡没有「方式」", visible("playback.crossfadeMode", tv))
        assertFalse("不是律动背景没有跟拍校准", visible("player.rhythmOffset", tv))
        assertFalse("没选自选颜色没有色板", visible("appearance.seed", tv))
        val unlinked = state(sync = SyncUiState())
        assertFalse("没连同步没有自动同步开关", visible("sync.autoSync", unlinked))
        assertFalse("转写要 Android 10", visible("player.traditional", state(sdk = 28)))
    }

    @Test
    fun appCatalogRejectsValuesTheSettingsPageCannotProduce() {
        val catalog = panelSettingsCatalog(state())
        assertNull(catalog["appearance.scale"]!!.normalize(JsonPrimitive(250)))
        assertNull(catalog["appearance.scale"]!!.normalize(JsonPrimitive(49)))
        assertNull("页面缩放只停在整数上", catalog["appearance.scale"]!!.normalize(JsonPrimitive(103.5)))
        assertNull(catalog["playback.speed"]!!.normalize(JsonPrimitive("3×")))
        assertNull(catalog["storage.cacheLimit"]!!.normalize(JsonPrimitive("64")))
        assertNull(catalog["player.rhythmOffset"]!!.normalize(JsonPrimitive(15)))
        assertNull(catalog["search.browseSource"]!!.normalize(JsonPrimitive("spotify")))
        assertNotNull(catalog["search.browseSource"]!!.normalize(JsonPrimitive("bilibili")))
        assertNull("不能搜的平台不能当首选", catalog["playback.pinned"]!!.normalize(JsonPrimitive("bilibili")))
        assertNotNull("有自定义音源时可以首选洛雪", catalog["playback.pinned"]!!.normalize(JsonPrimitive("lx")))
        assertNull(catalog["eq.band.0"]!!.normalize(JsonPrimitive(0.3)))
    }

    @Test
    fun appCatalogJsonGroupsLikeTheSettingsPage() {
        val json = panelSettingsCatalog(state()).toJson(state())
        val sections = json["sections"]!!.jsonArray.map { it.jsonObject["title"]!!.jsonPrimitive.content }
        assertEquals(
            listOf("外观", "播放页", "播放与换源", "播放上报", "均衡器", "K 歌", "音乐源", "搜索与浏览", "音乐库同步", "本地音乐", "存储", "关于与更新"),
            sections,
        )
        val sources = json["sections"]!!.jsonArray.map { it.jsonObject }.first { it["title"]!!.jsonPrimitive.content == "音乐源" }
        val groups = sources["groups"]!!.jsonArray.associate { group ->
            group.jsonObject["title"]!!.jsonPrimitive.content to
                group.jsonObject["items"]!!.jsonArray.map { it.jsonObject["title"]!!.jsonPrimitive.content }
        }
        assertEquals(listOf("网易云音乐", "QQ 音乐", "洛雪"), groups["已启用"])
    }
}
