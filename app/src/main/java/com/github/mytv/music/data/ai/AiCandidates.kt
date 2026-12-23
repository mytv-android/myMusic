package com.github.mytv.music.data.ai

/**
 * 候选歌单要控制 token：名称、数量、样本都裁剪，避免歌单多时把提示词撑爆。
 * 只做纯数据转换，读本地歌单由调用方负责。
 */
object AiCandidates {
    const val MAX_PLAYLISTS = 30
    const val MAX_SAMPLES = 8
    const val MAX_NAME_CHARS = 60
    const val MAX_SAMPLE_CHARS = 80

    fun build(inputs: List<AiPlaylistInput>): List<AiCandidate> =
        inputs.asSequence()
            .map { it.copy(id = it.id.trim(), name = it.name.trim()) }
            .filter { it.id.isNotEmpty() && it.name.isNotEmpty() }
            .take(MAX_PLAYLISTS)
            .map { input ->
                AiCandidate(
                    id = input.id,
                    name = input.name.take(MAX_NAME_CHARS),
                    trackCount = input.trackCount.coerceAtLeast(0),
                    samples = input.tracks.asSequence()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .take(MAX_SAMPLES)
                        .map { it.take(MAX_SAMPLE_CHARS) }
                        .toList(),
                )
            }
            .toList()
}
