package com.github.mytv.music.data.native

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spotify 整曲播放的纯解析：`track-playback` 的文件表、HLS 清单的加密方案改写、init 盒读取。
 *
 * JSON 与清单都按 MySpotify 抓到的真实形状构造，当作 golden vector 用——上游换字段名、
 * 换 METHOD 写法时这些断言会先炸。
 */
class SpotifyPlaybackTest {

    private val trackUri = "spotify:track:4cOdK2wGL76kbP7Dk5RPjL"

    private val playbackBody = """
        {"media":{"spotify:track:4cOdK2wGL76kbP7Dk5RPjL":{"item":{"track_type":"AUDIO","metadata":
        {"duration":210000,"name":"Never Gonna Give You Up"},"manifest":{"file_ids_mp4":[
        {"file_id":"aa11","format":11,"bitrate":128000,"track_type":"AUDIO"},
        {"file_id":"bb22","format":11,"bitrate":256000,"track_type":"AUDIO"}]}}}}}
    """.trimIndent()

    @Test
    fun `playback files carry both bitrates`() {
        val files = spotifyPlaybackFiles(NativeHttp.json.parseToJsonElement(playbackBody).jsonObject, trackUri)
        assertEquals(listOf("aa11" to 128000, "bb22" to 256000), files.map { it.fileId to it.bitrate })
    }

    @Test
    fun `region relink falls back to the first audio entry`() {
        val relinked = playbackBody.replace("spotify:track:4cOdK2wGL76kbP7Dk5RPjL", "spotify:track:zz99")
        val files = spotifyPlaybackFiles(NativeHttp.json.parseToJsonElement(relinked).jsonObject, trackUri)
        assertEquals(listOf("aa11", "bb22"), files.map { it.fileId })
    }

    @Test
    fun `dual format is used when the first names no audio`() {
        val body = """
            {"media":{"$trackUri":{"item":{"track_type":"AUDIO","manifest":{
            "file_ids_mp4":[],"file_ids_mp4_dual":[
            {"file_id":"cc33","format":11,"bitrate":128000,"track_type":"AUDIO"}]}}}}}
        """.trimIndent()
        val files = spotifyPlaybackFiles(NativeHttp.json.parseToJsonElement(body).jsonObject, trackUri)
        assertEquals(listOf("cc33" to 128000), files.map { it.fileId to it.bitrate })
    }

    @Test
    fun `cenc init makes the manifest say SAMPLE-AES-CTR`() {
        val manifest = "#EXTM3U\n" +
            "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"data:text/plain;base64,AAAAV3Bzc2g=\",KEYFORMATVERSIONS=\"1\"," +
            "KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"\n" +
            "#EXT-X-MAP:URI=\"https://audio4-ak.spotifycdn.com/audio/aa11\",BYTERANGE=\"1396@0\"\n"
        val adapted = adaptSpotifyManifest(manifest, "cenc")
        assertTrue(adapted.contains("METHOD=SAMPLE-AES-CTR,"))
        assertTrue(adapted.contains("urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"))
        assertTrue(adapted.contains("BYTERANGE=\"1396@0\""))
    }

    @Test
    fun `cbcs init keeps SAMPLE-AES`() {
        val manifest = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES-CTR,URI=\"data:text/plain;base64,AA==\"\n"
        assertTrue(adaptSpotifyManifest(manifest, "cbcs").contains("METHOD=SAMPLE-AES,"))
    }

    @Test
    fun `missing scheme assumes cenc`() {
        val manifest = "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"x\"\n"
        assertTrue(adaptSpotifyManifest(manifest, null).contains("METHOD=SAMPLE-AES-CTR"))
    }

    @Test
    fun `init scheme is read from the schm box`() {
        val init = ByteArray(64)
        // 一个最小的 moov：size + "schm" + version/flags + scheme_type + version
        "moov".toByteArray().copyInto(init, 4)
        "schm".toByteArray().copyInto(init, 20)
        init[16] = 0; init[17] = 0; init[18] = 0; init[19] = 0
        "cenc".toByteArray().copyInto(init, 28)
        assertEquals("cenc", spotifyInitScheme(init))
    }

    @Test
    fun `init without schm has no scheme`() {
        assertNull(spotifyInitScheme("moovtenc".toByteArray()))
    }

    @Test
    fun `session cookie is picked from a pasted jar`() {
        val values = parseSpotifyConfig("sp_dc=AQlong; sp_key=k; sp_t=t; client_id=abc")
        assertEquals("sp_dc=AQlong; sp_key=k; sp_t=t", spotifySessionCookie(values))
    }

    @Test
    fun `cookie value can arrive whole in json`() {
        val values = parseSpotifyConfig("""{"cookie":"sp_dc=AQlong; sp_key=k"}""")
        assertEquals("sp_dc=AQlong; sp_key=k", spotifySessionCookie(values))
    }
}
