package com.github.mytv.music.data.local

/** 删除一首本地歌走哪条路（按这台设备上有没有文件、来源和地址判断）。 */
enum class LocalDeleteRoute {
    /** 文件本来就不在这台设备上：只清记录。 */
    Forget,
    /** `file://`：应用私有目录里的“用 myMusic 打开”的文件，或者应用内文件夹选择器选的目录，直接删文件。 */
    File,
    /** 系统媒体库：Android 11 起走系统确认框，更早的系统直接删（需要权限）。 */
    Media,
    /** SAF 文件夹里的文档：要文件夹的写权限，直接调 DocumentsContract。 */
    Document,
}

object LocalDeleteRules {
    fun route(origin: String, uri: String, onDevice: Boolean): LocalDeleteRoute = when {
        !onDevice -> LocalDeleteRoute.Forget
        origin == LOCAL_ORIGIN_MEDIA -> LocalDeleteRoute.Media
        uri.startsWith("file:") -> LocalDeleteRoute.File
        else -> LocalDeleteRoute.Document
    }
}
