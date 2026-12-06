package com.github.mytv.music.data.sync

import com.github.mytv.music.data.webdav.WebDavAccount
import com.github.mytv.music.data.webdav.WebDavCertificate
import com.github.mytv.music.data.webdav.WebDavClient
import com.github.mytv.music.data.webdav.WebDavCondition
import com.github.mytv.music.data.webdav.WebDavErrorKind
import com.github.mytv.music.data.webdav.WebDavException
import com.github.mytv.music.data.webdav.WebDavMessages
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * 同步位置的第三个实现：同步文件放在 WebDAV 目录里的 `mymusic-library.json`。
 *
 * 接口里的 token 对 WebDAV 来说是 [WebDavAccount.encode] 出来的整个账号（含密码，只在内存里传），
 * 落盘由 SyncCoordinator 交给 WebDavAccountStore，和 Gist / Gitee 的令牌分开存。
 * remoteId 是同步文件相对服务器地址的路径，例如 `myMusic/mymusic-library.json`。
 *
 * 防覆盖靠 ETag：第一次建文件用 `If-None-Match: *`，之后用 `If-Match: <读到的 ETag>`；
 * 412 抛 [SyncFailureKind.Precondition]，SyncCoordinator 重新读、重新合并（和 Gist 发现云端变了一样）。
 *
 * 明文超过 [GZIP_OVER_BYTES] 时写入的是 gzip 正文（文件名不变）：歌单多时同步文件很容易超过
 * 自建 WebDAV 常见的 1 MB 请求上限（nginx 默认 `client_max_body_size 1m`），而 JSON 里大量重复的
 * 字段名能压到几分之一。读取按 gzip 头判断，明文文件照旧读。
 */
class WebDavSyncProvider(
    private val newClient: (WebDavAccount) -> WebDavClient = { WebDavClient(it) },
) : PlaylistSyncProvider {
    override val id = ID
    override val label = "WebDAV"
    override val fileName = FILE_NAME

    // 同一个账号复用同一个客户端：Digest 的 nonce 计数和连接池都挂在它上面
    private val clients = object : LinkedHashMap<String, WebDavClient>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WebDavClient>?) = size > 3
    }

    fun client(account: WebDavAccount): WebDavClient = synchronized(clients) {
        clients.getOrPut(account.encode()) { newClient(account) }
    }

    /** 只读服务器证书（不发请求、不带密码）。读完就丢，不占 [clients] 的位置。 */
    suspend fun probeCertificate(account: WebDavAccount): WebDavCertificate = newClient(account).probeCertificate()

    override suspend fun validate(token: String): RemoteAccount = call(token) { client, account ->
        client.ensureDirectory(account.normalizedDirectory)
        RemoteAccount(id = client.url(account.normalizedDirectory).toString(), login = account.hostLabel)
    }

    override suspend fun locate(token: String): String = call(token) { client, account ->
        val path = account.pathInDirectory(fileName)
        val existing = client.stat(path)
        if (existing != null && !existing.isCollection) path else ""
    }

    override suspend fun read(token: String, remoteId: String): RemoteFile = call(token) { client, _ ->
        val content = try {
            client.read(remoteId, maxBytes = MAX_READ_BYTES)
        } catch (error: WebDavException) {
            // 目录还在、文件被删了：“检查服务器地址”会把人带偏
            if (error.kind == WebDavErrorKind.NotFound) {
                throw SyncException(
                    SyncFailureKind.NotFound,
                    "WebDAV 目录里找不到 $fileName，可能被删了。重新连接会按本机数据重建。",
                )
            }
            if (error.message?.startsWith("文件太大") == true) {
                throw SyncException(
                    SyncFailureKind.Unknown,
                    "服务器上的同步文件超过 ${MAX_READ_BYTES / (1024 * 1024)} MB，本机读不了这么大的文件。" +
                        "请整理掉不用的歌单后再同步。",
                )
            }
            throw error
        }
        RemoteFile(
            id = remoteId,
            content = unpack(content.bytes),
            revision = content.etag.orEmpty(),
            updatedAt = content.lastModified ?: 0L,
            htmlUrl = "",
        )
    }

    override suspend fun create(token: String, content: String): RemoteFile = call(token) { client, account ->
        client.ensureDirectory(account.normalizedDirectory)
        val path = account.pathInDirectory(fileName)
        write(client, path, content, WebDavCondition.IfNoneMatchAny)
    }

    override suspend fun update(
        token: String,
        remoteId: String,
        content: String,
        expectedRevision: String,
    ): RemoteFile = call(token) { client, _ ->
        write(client, remoteId, content, WebDavCondition.ifMatch(expectedRevision))
    }

    private suspend fun write(client: WebDavClient, path: String, content: String, condition: WebDavCondition): RemoteFile {
        val plain = content.toByteArray(Charsets.UTF_8)
        val result = client.putBytes(path, pack(plain), WebDavClient.JSON, condition)
        // 不少服务器 PUT 不回 ETag，补一次 HEAD；拿不到就留空，比较时退回按内容比
        val head = if (result.etag == null) runCatching { client.head(path) }.getOrNull() else null
        return RemoteFile(
            id = path,
            content = content,
            revision = result.etag ?: head?.etag.orEmpty(),
            updatedAt = head?.lastModified ?: System.currentTimeMillis(),
            htmlUrl = "",
        )
    }

    /** 大文件压成 gzip；小文件或压不小的时候保持明文（直接打开也能看）。 */
    private fun pack(bytes: ByteArray): ByteArray {
        if (bytes.size <= GZIP_OVER_BYTES) return bytes
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        val packed = out.toByteArray()
        return if (packed.size < bytes.size) packed else bytes
    }

    /** 按 gzip 头判断：本版本上传的大文件是 gzip，旧版本和手动放进来的都是明文。 */
    private fun unpack(bytes: ByteArray): String {
        if (bytes.size < 2 || bytes[0] != 0x1f.toByte() || bytes[1] != 0x8b.toByte()) {
            return bytes.toString(Charsets.UTF_8)
        }
        val out = ByteArrayOutputStream()
        try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_INFLATED_BYTES) {
                        throw SyncException(
                            SyncFailureKind.Corrupt,
                            "同步文件解压后超过 ${MAX_INFLATED_BYTES / (1024 * 1024)} MB，已停止读取。",
                        )
                    }
                }
            }
        } catch (error: java.io.IOException) {
            throw SyncException(SyncFailureKind.Corrupt, "同步文件解压失败，文件可能已经损坏。")
        }
        return out.toString("UTF-8")
    }

    private suspend fun <T> call(token: String, block: suspend (WebDavClient, WebDavAccount) -> T): T {
        val account = WebDavAccount.decode(token)
            ?: throw SyncException(SyncFailureKind.Auth, "WebDAV 账号信息不完整，请重新连接。")
        val client = try {
            client(account)
        } catch (error: WebDavException) {
            throw SyncException(SyncFailureKind.Unknown, WebDavMessages.describe(error, account))
        }
        return try {
            block(client, account)
        } catch (error: CancellationException) {
            throw error
        } catch (error: SyncException) {
            throw error
        } catch (error: WebDavException) {
            throw SyncException(failureKind(error.kind), WebDavMessages.describe(error, account))
        } catch (error: Exception) {
            throw SyncException(
                SyncFailureKind.Unknown,
                error.message?.takeIf { it.isNotBlank() } ?: "同步失败（${error.javaClass.simpleName}）",
            )
        }
    }

    companion object {
        const val ID = "webdav"
        const val FILE_NAME = "mymusic-library.json"

        /** 明文上限 16 MB（见 SyncSizeBudget）；读的时候按压缩后的正文放宽到同一上限。 */
        private const val MAX_READ_BYTES = 16L * 1024 * 1024

        /** 解压后的上限：防目录里被放进一个压缩炸弹。 */
        private const val MAX_INFLATED_BYTES = 64 * 1024 * 1024

        /** 明文超过 1 MB 就 gzip：自建 WebDAV 最常见的是 nginx 默认的 1 MB 请求上限。 */
        private const val GZIP_OVER_BYTES = 1024 * 1024

        internal fun failureKind(kind: WebDavErrorKind): SyncFailureKind = when (kind) {
            WebDavErrorKind.Unauthorized -> SyncFailureKind.Auth
            WebDavErrorKind.Forbidden -> SyncFailureKind.Permission
            WebDavErrorKind.NotFound -> SyncFailureKind.NotFound
            WebDavErrorKind.PreconditionFailed -> SyncFailureKind.Precondition
            // 证书对不上也按网络错误让 WorkManager 退避重试：握手阶段就失败，密码发不出去，重试无害；
            // 酒店 Wi-Fi 这类劫持 TLS 的网络换掉以后，下一次重试就自己好了，不该一直卡住自动同步
            WebDavErrorKind.Network, WebDavErrorKind.Tls, WebDavErrorKind.UntrustedCertificate,
            WebDavErrorKind.CertificateChanged -> SyncFailureKind.Network
            WebDavErrorKind.InvalidResponse -> SyncFailureKind.Corrupt
            else -> SyncFailureKind.Unknown
        }
    }
}
