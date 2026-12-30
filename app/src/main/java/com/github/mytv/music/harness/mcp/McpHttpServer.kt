package com.github.mytv.music.harness.mcp

import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest

/**
 * 局域网 MCP HTTP 服务端（基于项目既有的 NanoHTTPD）。
 *
 * - 路由：POST /mcp（JSON-RPC 2.0），GET / DELETE /mcp 返回 405；
 * - 来源限制：仅放行回环、RFC1918 私网、链路本地与 CGNAT/Tailscale（100.64.0.0/10）；
 * - 鉴权：要求 Authorization: Bearer <token>，恒定时间比较；
 * - 防 DNS rebinding：带 Origin 头时校验是否同源，不返回 CORS *。
 */
internal class McpHttpServer(
    bindHost: String? = null,
    port: Int,
    private val tokenProvider: () -> String,
    private val handler: McpProtocolHandler,
) : NanoHTTPD(bindHost, port) {

    override fun serve(session: IHTTPSession): Response {
        val remoteIp = session.remoteIpAddress.orEmpty()
        if (!isTrustedLanAddress(remoteIp)) {
            return jsonError(Response.Status.FORBIDDEN, "仅允许局域网或内网隧道设备访问")
        }

        val uri = session.uri.orEmpty().trimEnd('/').ifEmpty { "/" }
        if (uri != MCP_PATH) {
            return jsonError(Response.Status.NOT_FOUND, "Not Found")
        }

        val origin = session.headers["origin"]
        if (!origin.isNullOrBlank() && !isAllowedOrigin(origin, session.headers["host"])) {
            return jsonError(Response.Status.FORBIDDEN, "Origin not allowed")
        }

        val expectedToken = tokenProvider()
        val authHeader = session.headers["authorization"]
        if (!isValidBearerToken(authHeader, expectedToken)) {
            return jsonError(Response.Status.UNAUTHORIZED, "Unauthorized").apply {
                addHeader("WWW-Authenticate", "Bearer")
            }
        }

        return when (session.method) {
            Method.POST -> handlePost(session)
            Method.GET, Method.DELETE -> jsonError(Response.Status.METHOD_NOT_ALLOWED, "Method Not Allowed").apply {
                addHeader("Allow", "POST")
            }
            else -> jsonError(Response.Status.METHOD_NOT_ALLOWED, "Method Not Allowed").apply {
                addHeader("Allow", "POST")
            }
        }
    }

    private fun handlePost(session: IHTTPSession): Response {
        val rawBody = readRequestBody(session)
            ?: return jsonError(Response.Status.BAD_REQUEST, "请求体过大或读取失败")

        val headerMethod = session.headers["mcp-method"]
        val headerName = session.headers["mcp-name"]

        val reply = runBlocking {
            handler.handlePost(
                rawBody = rawBody,
                headerMethod = headerMethod,
                headerName = headerName,
            )
        }

        val status = when (reply.statusCode) {
            200 -> Response.Status.OK
            202 -> Response.Status.ACCEPTED
            400 -> Response.Status.BAD_REQUEST
            401 -> Response.Status.UNAUTHORIZED
            403 -> Response.Status.FORBIDDEN
            405 -> Response.Status.METHOD_NOT_ALLOWED
            else -> Response.Status.INTERNAL_ERROR
        }
        val body = reply.body.orEmpty()
        return newFixedLengthResponse(status, "application/json; charset=UTF-8", body).applySecurityHeaders()
    }

    private fun readRequestBody(session: IHTTPSession): String? {
        val contentLength = session.headers["content-length"]?.trim()?.toLongOrNull() ?: return null
        if (contentLength < 0 || contentLength > MAX_BODY_BYTES) return null
        if (contentLength == 0L) return ""

        val input = session.inputStream
        val out = ByteArrayOutputStream(contentLength.toInt().coerceAtMost(64 * 1024))
        val buffer = ByteArray(8192)
        var remaining = contentLength
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
        if (remaining != 0L) return null
        return out.toString(Charsets.UTF_8.name())
    }

    private fun jsonError(status: Response.Status, message: String): Response {
        val payload = buildJsonObject { put("error", message) }.toString()
        return newFixedLengthResponse(status, "application/json; charset=UTF-8", payload)
            .applySecurityHeaders()
            .apply {
                // 提前拒绝 POST 请求时可能尚未消费请求体，显式关闭连接避免 Keep-Alive 复用读到残留字节。
                addHeader("Connection", "close")
                setKeepAlive(false)
            }
    }

    private fun Response.applySecurityHeaders(): Response {
        addHeader("Cache-Control", "no-store")
        addHeader("X-Content-Type-Options", "nosniff")
        addHeader("Referrer-Policy", "no-referrer")
        return this
    }

    companion object {
        const val MCP_PATH = "/mcp"
        private const val MAX_BODY_BYTES = 1024L * 1024L

        internal fun isValidBearerToken(authHeader: String?, expectedToken: String): Boolean {
            if (expectedToken.isBlank() || authHeader.isNullOrBlank()) return false
            val trimmed = authHeader.trim()
            if (!trimmed.startsWith("Bearer ", ignoreCase = true)) return false
            val provided = trimmed.substring(7).trim()
            if (provided.isEmpty()) return false
            return MessageDigest.isEqual(
                provided.toByteArray(Charsets.UTF_8),
                expectedToken.toByteArray(Charsets.UTF_8),
            )
        }

        internal fun isAllowedOrigin(origin: String, hostHeader: String?): Boolean {
            if (hostHeader.isNullOrBlank()) return false
            val parsed = runCatching { URI(origin) }.getOrNull() ?: return false
            val originHost = parsed.host?.lowercase() ?: return false
            val expectedHost = hostHeader.substringBefore(':').trim().lowercase()
            return originHost == expectedHost
        }

        /**
         * 放行回环、私网（RFC1918）、链路本地、IPv6 ULA/LLA，以及 CGNAT / Tailscale（100.64.0.0/10）。
         */
        internal fun isTrustedLanAddress(rawIp: String): Boolean {
            val cleaned = rawIp.trim().substringBefore('%')
            if (cleaned.isEmpty()) return false
            val addr = runCatching { InetAddress.getByName(cleaned) }.getOrNull() ?: return false
            if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress) {
                return true
            }
            if (addr is Inet4Address) {
                val b = addr.address
                val b0 = b[0].toInt() and 0xFF
                val b1 = b[1].toInt() and 0xFF
                // 100.64.0.0/10 (RFC 6598 CGNAT / Tailscale)
                if (b0 == 100 && (b1 and 0xC0) == 64) return true
            }
            if (addr is Inet6Address) {
                val b0 = addr.address[0].toInt() and 0xFF
                // fc00::/7 (Unique Local Address)
                if ((b0 and 0xFE) == 0xFC) return true
            }
            return false
        }
    }
}
