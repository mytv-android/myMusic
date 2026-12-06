package com.github.mytv.music.data.lx

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 读一个自定义音源脚本文件（`.js`）。设置页的「选择 .js 脚本」和外面「用 myMusic 打开」/「分享到
 * myMusic」走同一处：最多读 [MAX_SCRIPT_BYTES]，超了直接报错，不给半个脚本。
 */
internal object LxScriptFiles {
    suspend fun read(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_SCRIPT_BYTES) throw IllegalArgumentException("脚本超过 2 MB，无法导入")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: throw IllegalArgumentException("无法读取所选文件")
        decodeUtf8(bytes)
    }
}
