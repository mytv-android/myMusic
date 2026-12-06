package com.github.mytv.music.ape

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory

/** 在默认提取器前面加 APE；非 APE 文件由 [ApeHeader.sniff] 快速拒绝。 */
@UnstableApi
class ApeExtractorsFactory @JvmOverloads constructor(
    private val delegate: ExtractorsFactory = DefaultExtractorsFactory(),
) : ExtractorsFactory {

    override fun createExtractors(): Array<Extractor> =
        arrayOf<Extractor>(ApeExtractor()) + delegate.createExtractors()

    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>,
    ): Array<Extractor> =
        arrayOf<Extractor>(ApeExtractor()) + delegate.createExtractors(uri, responseHeaders)
}
