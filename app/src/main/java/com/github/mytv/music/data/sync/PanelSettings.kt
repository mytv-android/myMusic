package com.github.mytv.music.data.sync

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 手机面板上「全部设置」的通用模型：每一项是一个开关、单选、滑块或短文本，读写都走同一份目录，
 * 网页只按 [PanelSettingKind] 通用地画。手机传来的值先按目录校验（选项在不在、范围和步长、长度），
 * 通不过的不会碰到电视。
 *
 * [S] 是读值的来源、[W] 是写值的入口：应用里是界面状态和 MusicActions，测试里随便拿个 Map 就行。
 */
internal sealed interface PanelSettingKind {
    val wire: String

    data object Switch : PanelSettingKind {
        override val wire = "switch"
    }

    data class Choice(val options: List<PanelOption>) : PanelSettingKind {
        override val wire = "choice"

        init {
            require(options.size >= 2) { "单选至少两个选项" }
            require(options.map { it.value }.toSet().size == options.size) { "选项值重复" }
        }
    }

    /**
     * 数值；[decimals] 是线上值和显示的小数位，[unit] 拼在显示值后面，
     * [minLabel] 是取最小值时的叫法（音量 0 叫「静音」、缓存 0 叫「关闭」）。
     */
    data class Slider(
        val min: Double,
        val max: Double,
        val step: Double,
        val unit: String = "",
        val decimals: Int = 0,
        val minLabel: String = "",
    ) : PanelSettingKind {
        override val wire = "slider"

        init {
            require(min < max && step > 0) { "范围不对" }
        }
    }

    data class Text(val maxLength: Int, val placeholder: String = "") : PanelSettingKind {
        override val wire = "text"
    }
}

/** 单选的一个选项；[color] 是色板这类选项的色块（`#RRGGBB`），手机在名字前画一个圆点。 */
internal data class PanelOption(val value: String, val label: String, val color: String? = null)

internal class PanelSetting<S, W>(
    val id: String,
    val section: String,
    /** 分区里的小标题（App 里的 SectionLabel）；一组只有一项、标题和组名一样时手机不重复写组名。 */
    val group: String,
    val title: String,
    val kind: PanelSettingKind,
    /** 线上值：开关是布尔，单选和文本是字符串，滑块是数。读不到合法值时返回 null。 */
    val read: (S) -> JsonPrimitive?,
    /** 值已经过 [normalize]。 */
    val write: (W, JsonPrimitive) -> Unit,
    /** 和 App 里一样，有些项只在别的设置取某个值时出现。 */
    val visible: (S) -> Boolean = { true },
    /** 滑块的自定义显示（比如跟拍校准的「画面晚 20 毫秒」）；为空按数值加单位。 */
    val format: ((Double) -> String)? = null,
) {
    /** 校验手机传来的值，不合法返回 null；合法的统一成目录里的形状（比如滑块按步长取整）。 */
    fun normalize(raw: JsonElement?): JsonPrimitive? {
        val primitive = raw as? JsonPrimitive ?: return null
        return when (val kind = kind) {
            PanelSettingKind.Switch -> if (primitive.isString) null else primitive.booleanOrNull?.let(::JsonPrimitive)
            is PanelSettingKind.Choice -> primitive.takeIf { it.isString }?.content
                ?.takeIf { value -> kind.options.any { it.value == value } }
                ?.let(::JsonPrimitive)
            is PanelSettingKind.Slider -> {
                if (primitive.isString) return null
                val value = primitive.doubleOrNull?.takeIf { it.isFinite() } ?: return null
                if (value < kind.min - EPSILON || value > kind.max + EPSILON) return null
                val steps = (value - kind.min) / kind.step
                if (abs(steps - steps.roundToLong()) > 1e-6) return null
                val snapped = roundTo(kind.min + steps.roundToLong() * kind.step, kind.decimals)
                if (kind.decimals <= 0) JsonPrimitive(snapped.roundToLong()) else JsonPrimitive(snapped)
            }
            is PanelSettingKind.Text -> {
                if (!primitive.isString) return null
                val text = primitive.content.trim()
                if (text.length > kind.maxLength || text.any { it.isISOControl() }) return null
                JsonPrimitive(text)
            }
        }
    }

    /** 行尾显示的值。 */
    fun display(value: JsonPrimitive?): String {
        if (value == null) return ""
        return when (val kind = kind) {
            PanelSettingKind.Switch -> if (value.booleanOrNull == true) "开" else "关"
            is PanelSettingKind.Choice -> kind.options.firstOrNull { it.value == value.content }?.label.orEmpty()
            is PanelSettingKind.Slider -> value.doubleOrNull?.let { number ->
                when {
                    format != null -> format.invoke(number)
                    kind.minLabel.isNotEmpty() && abs(number - kind.min) < 1e-9 -> kind.minLabel
                    else -> formatNumber(number, kind.decimals) + kind.unit
                }
            }.orEmpty()
            is PanelSettingKind.Text -> value.content
        }
    }

    private companion object {
        const val EPSILON = 1e-9
    }
}

internal sealed interface PanelSettingResult {
    data class Ok(val title: String, val value: JsonPrimitive, val display: String) : PanelSettingResult
    data object Unknown : PanelSettingResult
    data object Invalid : PanelSettingResult

    /** 这项现在不显示（比如没开切歌过渡时的过渡时长），不接受写入。 */
    data object Hidden : PanelSettingResult
}

internal class PanelSettingsCatalog<S, W>(val items: List<PanelSetting<S, W>>) {
    private val byId = items.associateBy { it.id }

    init {
        require(byId.size == items.size) { "设置 id 重复：" + items.groupBy { it.id }.filterValues { it.size > 1 }.keys }
    }

    operator fun get(id: String): PanelSetting<S, W>? = byId[id]

    /**
     * 按分区、小标题排好的当前值，只含此刻看得见的项；顺序就是目录里第一次出现的顺序。
     * 形状：`{sections: [{title, groups: [{title, items: [...]}]}]}`。
     */
    fun toJson(state: S): JsonObject = buildJsonObject {
        val visible = items.filter { runCatching { it.visible(state) }.getOrDefault(false) }
        put(
            "sections",
            buildJsonArray {
                visible.groupBy { it.section }.forEach { (section, rows) ->
                    add(
                        buildJsonObject {
                            put("title", section)
                            put(
                                "groups",
                                buildJsonArray {
                                    rows.groupBy { it.group }.forEach { (group, members) ->
                                        add(
                                            buildJsonObject {
                                                put("title", group)
                                                put("items", buildJsonArray { members.forEach { add(itemJson(it, state)) } })
                                            },
                                        )
                                    }
                                },
                            )
                        },
                    )
                }
            },
        )
    }

    /** 校验并写入；[state] 用来判断这项此刻能不能改。在电视主线程上调用。 */
    fun write(state: S, target: W, id: String, raw: JsonElement?): PanelSettingResult {
        val item = byId[id] ?: return PanelSettingResult.Unknown
        val value = item.normalize(raw) ?: return PanelSettingResult.Invalid
        if (!runCatching { item.visible(state) }.getOrDefault(false)) return PanelSettingResult.Hidden
        item.write(target, value)
        return PanelSettingResult.Ok(item.title, value, item.display(value))
    }

    private fun itemJson(item: PanelSetting<S, W>, state: S): JsonObject = buildJsonObject {
        val value = runCatching { item.read(state) }.getOrNull()
        put("id", item.id)
        put("title", item.title)
        put("kind", item.kind.wire)
        value?.let { put("value", it) }
        put("display", item.display(value))
        when (val kind = item.kind) {
            is PanelSettingKind.Choice -> put(
                "options",
                buildJsonArray {
                    kind.options.forEach { option ->
                        add(
                            buildJsonObject {
                                put("value", option.value)
                                put("label", option.label)
                                option.color?.let { put("color", it) }
                            },
                        )
                    }
                },
            )
            is PanelSettingKind.Slider -> {
                put("min", kind.min)
                put("max", kind.max)
                put("step", kind.step)
                put("unit", kind.unit)
                put("decimals", kind.decimals)
                put("minLabel", kind.minLabel)
            }
            is PanelSettingKind.Text -> {
                put("maxLength", kind.maxLength)
                put("placeholder", kind.placeholder)
            }
            PanelSettingKind.Switch -> Unit
        }
    }
}

/** 面板读写设置的入口；在哪个线程、怎么拿到最新状态由宿主决定。 */
internal interface PanelSettingsAccess {
    suspend fun snapshot(): JsonObject
    suspend fun write(id: String, value: JsonElement?): PanelSettingResult
}

/**
 * 把目录和「怎么拿状态、怎么写」接起来。目录按当前状态现建（平台列表、均衡器频段、自定义音源这些会变），
 * 所以读写都在 [onTv] 里做：它负责切到电视主线程，读到的状态和写入的入口是同一刻的。
 */
internal class PanelSettingsEndpoint<S, W>(
    private val catalog: (S) -> PanelSettingsCatalog<S, W>,
    private val state: () -> S,
    private val target: () -> W,
    private val onTv: suspend (block: () -> Unit) -> Unit = { it() },
) : PanelSettingsAccess {
    override suspend fun snapshot(): JsonObject {
        var json = JsonObject(emptyMap())
        onTv {
            val current = state()
            json = catalog(current).toJson(current)
        }
        return json
    }

    override suspend fun write(id: String, value: JsonElement?): PanelSettingResult {
        var result: PanelSettingResult = PanelSettingResult.Invalid
        onTv {
            val current = state()
            result = catalog(current).write(current, target(), id, value)
        }
        return result
    }
}

private fun roundTo(value: Double, decimals: Int): Double {
    var scale = 1.0
    repeat(decimals) { scale *= 10 }
    return Math.round(value * scale) / scale
}

internal fun formatNumber(value: Double, decimals: Int): String =
    if (decimals <= 0) Math.round(value).toString() else "%.${decimals}f".format(java.util.Locale.ROOT, value)
