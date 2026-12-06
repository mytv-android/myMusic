package com.github.mytv.music.ape

import androidx.annotation.Keep
import java.io.Closeable

/** Monkey's Audio 解码器的 JNI 包装；同一实例只在一个加载线程上使用。 */
@Keep
internal class ApeDecoderJni : Closeable {
    private var handle = 0L

    fun open(header: ByteArray, fileLength: Long): Boolean {
        close()
        handle = nativeOpen(header, fileLength)
        return handle != 0L
    }

    fun feed(offset: Long, data: ByteArray, length: Int) {
        if (handle != 0L) nativeFeed(handle, offset, data, length)
    }

    /** 返回解码出的 block 数；负数表示官方 SDK 的错误码取反。 */
    fun decode(startBlock: Long, blocks: Int, output: ByteArray): Int =
        if (handle == 0L) -1 else nativeDecode(handle, startBlock, blocks, output)

    fun trim(keepFrom: Long) {
        if (handle != 0L) nativeTrim(handle, keepFrom)
    }

    override fun close() {
        if (handle != 0L) {
            nativeClose(handle)
            handle = 0L
        }
    }

    private external fun nativeOpen(header: ByteArray, fileLength: Long): Long
    private external fun nativeFeed(handle: Long, offset: Long, data: ByteArray, length: Int)
    private external fun nativeDecode(handle: Long, startBlock: Long, blocks: Int, output: ByteArray): Int
    private external fun nativeTrim(handle: Long, keepFrom: Long)
    private external fun nativeClose(handle: Long)

    companion object {
        init {
            System.loadLibrary("apeJNI")
        }
    }
}
