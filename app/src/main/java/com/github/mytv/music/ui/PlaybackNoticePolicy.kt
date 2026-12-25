package com.github.mytv.music.ui

/**
 * 自动匹配、自动换源和断流恢复成功只更新当前来源，不生成浮层提示（#175）。
 * 只保留跳曲失败、试听限制，以及用户明确选择的平台不可用这三类需要知晓的信息。
 */
internal fun resolvedPlaybackNotice(
    skipped: String? = null,
    isPreview: Boolean = false,
    selectedSourceFallback: String? = null,
): String = listOfNotNull(
    skipped?.takeIf { it.isNotBlank() },
    selectedSourceFallback?.takeIf { it.isNotBlank() },
    "当前为试听片段".takeIf { isPreview },
).joinToString("；")
