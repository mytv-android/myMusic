package com.github.mytv.music.ui.playlists

import com.github.mytv.music.data.ListeningMode
import com.github.mytv.music.data.PlaylistCategory
import java.util.Locale

/**
 * 「全部音源」的虚拟筛选 id。它只存在于界面与 ViewModel 的筛选层；
 * 任何取数、分页、刷新都必须拆回真实的 providerId，绝不能把它交给 Repository。
 */
const val ALL_PLAYLIST_SOURCES = "all"

/** 一个平台成功返回的分类列表；失败不进入聚合，只在来源级错误里保留。 */
data class ProviderCategories(
    val providerId: String,
    val providerName: String,
    val categories: List<PlaylistCategory>,
)

/**
 * 聚合分类下的一个平台分支：保留原 providerId 和 categoryId，
 * 进入分类后按它分别取数、分页和重试，不能把不同平台的原生分类混成一个请求。
 */
data class CategoryBranch(
    val providerId: String,
    val providerName: String,
    val categoryId: String,
    val group: String,
    val originalName: String,
    /** 平台实际提供的数量；null 表示平台没给，界面显示“未提供数量”，不能补 0。 */
    val count: Int? = null,
)

/** 跨平台汇总后的分类；同名且分组语义一致才合并，[branches] 保留各平台的原生身份。 */
data class AggregateCategory(
    val key: String,
    val name: String,
    val group: String,
    val branches: List<CategoryBranch>,
)

/**
 * 已确认同义的分组名：不同平台把“曲风”写成“风格”时仍是同一个语义。
 * 没有列在这里的分组一律按原样区分，避免把“心情”和“场景”这类不同语义硬合并。
 */
private val GROUP_ALIASES: Map<String, String> = mapOf(
    "风格" to "曲风",
    "音乐风格" to "曲风",
    "genre" to "曲风",
)

internal fun normalizedCategoryGroup(group: String): String {
    val trimmed = group.trim()
    if (trimmed.isEmpty()) return "其他"
    return GROUP_ALIASES[trimmed.lowercase(Locale.ROOT)] ?: trimmed
}

/** 名称严格匹配：只忽略首尾空白和大小写，不做模糊相似或跨语言猜测。 */
internal fun normalizedCategoryName(name: String): String = name.trim().lowercase(Locale.ROOT)

/**
 * 跨平台分类汇总。合并条件是「分组语义一致 + 名称严格相同」；
 * 同一个平台在同一组里出现重复分类时只保留第一条，避免进入后重复加载同一来源。
 */
fun aggregateCategories(sources: List<ProviderCategories>): List<AggregateCategory> {
    val merged = LinkedHashMap<String, MutableList<CategoryBranch>>()
    val names = LinkedHashMap<String, String>()
    val groups = LinkedHashMap<String, String>()
    sources.forEach { source ->
        source.categories.forEach { category ->
            // id 为空的是平台自己的“全部”伪分类，不参与跨平台聚合
            if (category.id.isBlank() || category.name.isBlank()) return@forEach
            val group = normalizedCategoryGroup(category.group)
            val key = "$group|${normalizedCategoryName(category.name)}"
            val branches = merged.getOrPut(key) { mutableListOf() }
            // 同平台同名同组只收一次，保留平台返回的第一条原生 id
            if (branches.any { it.providerId == source.providerId }) return@forEach
            groups.putIfAbsent(key, group)
            names.putIfAbsent(key, category.name.trim())
            branches += CategoryBranch(
                providerId = source.providerId,
                providerName = source.providerName,
                categoryId = category.id,
                group = category.group.trim().ifBlank { "其他" },
                originalName = category.name.trim(),
                count = category.count,
            )
        }
    }
    return merged.map { (key, branches) ->
        AggregateCategory(
            key = key,
            name = names.getValue(key),
            group = groups.getValue(key),
            branches = branches,
        )
    }
}

/** 聚合分类的分组 chip，固定“全部”在首位。 */
fun aggregateCategoryGroups(categories: List<AggregateCategory>): List<String> =
    listOf("全部") + categories.map { it.group }.distinct()

/** 当前分组下可见的聚合分类。 */
fun visibleAggregateCategories(categories: List<AggregateCategory>, group: String): List<AggregateCategory> =
    categories.filter { group == "全部" || it.group == group }

/**
 * 平台实际提供的数量文案；null 返回 null，由界面显示“未提供数量”。
 * 不在这里做求和或按页数推算，避免把未提供的来源算成 0。
 */
fun categoryCountLabel(count: Int?): String? = count?.let { "共 $it 个歌单" }

/** 一个平台负责的听歌模式；模式本身保留 source，同名模式在不同平台也不能合并。 */
data class ProviderListeningModes(
    val providerId: String,
    val providerName: String,
    val modes: List<ListeningMode> = emptyList(),
)

/**
 * 全音源听歌模式按平台分组。这里只补缺失的 source（启动时用它找到所属平台），
 * 不按名称去重：不同平台的“默认模式”是两个独立入口。
 */
fun listeningModesForSource(
    providerId: String,
    providerName: String,
    modes: List<ListeningMode>,
): ProviderListeningModes = ProviderListeningModes(
    providerId = providerId,
    providerName = providerName,
    modes = modes.map { mode -> if (mode.source.isBlank()) mode.copy(source = providerId) else mode },
)
