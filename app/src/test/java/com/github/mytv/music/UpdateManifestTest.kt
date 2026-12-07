package com.github.mytv.music

import com.github.mytv.music.data.update.UpdateApk
import com.github.mytv.music.data.update.UpdateManifest
import com.github.mytv.music.data.update.selectApk
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesReleaseManifest() {
        val raw = """
            {
              "schema": "mymusic.update",
              "channel": "stable",
              "versionCode": 129,
              "versionName": "1.0.0.129",
              "tag": "v1.0.0.129",
              "publishedAt": "2026-10-20T08:00:00Z",
              "minSdk": 23,
              "apk": {
                "url": "https://github.com/mytv-android/myMusic/releases/download/v1.0.0.129/myMusic-1.0.0.129.apk",
                "size": 19293798,
                "sha256": "8b0f9c4e"
              },
              "notes": ["自建歌单可以同步到 Gitee 代码片段。", "修复换源播放中断后进度没有恢复的问题。"]
            }
        """.trimIndent()

        val manifest = json.decodeFromString<UpdateManifest>(raw)

        assertEquals("mymusic.update", manifest.schema)
        assertEquals(129L, manifest.versionCode)
        assertEquals("1.0.0.129", manifest.versionName)
        assertEquals(23, manifest.minSdk)
        assertEquals(19293798L, manifest.apk.size)
        assertEquals("8b0f9c4e", manifest.apk.sha256)
        assertEquals(2, manifest.notes.size)
        assertTrue(manifest.notes.first().contains("Gitee"))
    }

    @Test
    fun requiresExactly64HexCharactersForSha256() {
        val valid = "8b0f9c4e".repeat(8)
        assertTrue(UpdateApk(sha256 = valid).hasValidSha256())
        assertTrue(UpdateApk(sha256 = valid.uppercase()).hasValidSha256())
        assertFalse(UpdateApk(sha256 = valid.dropLast(1)).hasValidSha256())
        assertFalse(UpdateApk(sha256 = valid + "0").hasValidSha256())
        assertFalse(UpdateApk(sha256 = "g".repeat(64)).hasValidSha256())
        assertFalse(UpdateApk(sha256 = " $valid").hasValidSha256())
    }

    @Test
    fun ignoresUnknownFieldsForForwardCompatibility() {
        val raw = """
            {
              "schema": "mymusic.update",
              "channel": "stable",
              "versionCode": 130,
              "versionName": "1.0.0.130",
              "futureField": {"nested": true},
              "apk": {"url": "https://example.invalid/app.apk", "size": 1, "sha256": "abc"}
            }
        """.trimIndent()

        val manifest = json.decodeFromString<UpdateManifest>(raw)

        assertEquals(130L, manifest.versionCode)
        assertEquals("https://example.invalid/app.apk", manifest.apk.url)
    }

    @Test
    fun selectsPreferredAbiButDoesNotRejectUnknownAbi() {
        val arm32 = UpdateApk(url = "arm32.apk", size = 1, sha256 = "a")
        val arm64 = UpdateApk(url = "arm64.apk", size = 2, sha256 = "b")
        val manifest = UpdateManifest(
            packages = mapOf(
                "com.github.mytv.music" to mapOf(
                    "armeabi-v7a" to arm32,
                    "arm64-v8a" to arm64,
                ),
            ),
        )

        assertEquals(arm64, manifest.selectApk("com.github.mytv.music", listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(arm32, manifest.selectApk("com.github.mytv.music", listOf("armeabi-v7a", "arm64-v8a")))
        assertEquals(arm32, manifest.selectApk("com.github.mytv.music", listOf("x86")))
    }

    @Test
    fun fallsBackToFirstPackageWithoutRejectingPackageMismatch() {
        val first = UpdateApk(url = "first.apk", size = 1, sha256 = "a")
        val second = UpdateApk(url = "second.apk", size = 2, sha256 = "b")
        val manifest = UpdateManifest(
            packages = mapOf(
                "example.other" to mapOf(
                    "arm64-v8a" to first,
                    "x86_64" to second,
                ),
            ),
        )

        assertEquals(first, manifest.selectApk("com.github.mytv.music", listOf("x86")))
    }

    @Test
    fun usesTopLevelApkWithoutPackageOrAbiRestrictions() {
        val legacy = UpdateApk(url = "universal.apk", size = 3, sha256 = "c")
        val manifest = UpdateManifest(apk = legacy)

        assertEquals(legacy, manifest.selectApk("com.mytv.mymusic", listOf("arm64-v8a")))
        assertEquals(legacy, manifest.selectApk("com.github.mytv.music", listOf("x86")))
    }

    @Test
    fun installerDeclaresSessionPermissionsAndStaticReceivers() {
        val manifest = locate("src/main/AndroidManifest.xml").readText()

        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        assertTrue(manifest.contains("android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"))
        assertTrue(manifest.contains("android:name=\".data.update.InstallStatusReceiver\""))
        assertTrue(manifest.contains("android:name=\".data.update.PackageReplacedReceiver\""))
        assertTrue(manifest.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertFalse("主安装路径不能再打开 APK Intent", manifest.contains("android.intent.action.INSTALL_PACKAGE"))
        assertFalse("主安装路径不再需要 APK MIME 查询", manifest.contains("application/vnd.android.package-archive"))
    }

    private fun locate(relative: String): java.io.File {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val hit = listOf(java.io.File(dir, relative), java.io.File(dir, "app/$relative"))
                .firstOrNull { it.isFile }
            if (hit != null) return hit
            dir = dir.parentFile
        }
        throw AssertionError("找不到 $relative")
    }
}
