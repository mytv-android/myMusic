package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchSuggestionParsingTest {

    @Test
    fun `netease suggest keeps songs then artists and dedupes`() {
        val names = NetEaseProvider().parseSearchSuggestions(
            """
            {
              "code": 200,
              "result": {
                "songs": [{"name": "发如雪"}, {"name": "发如雪"}],
                "artists": [{"name": "周杰伦"}],
                "albums": [{"name": "十一月的萧邦"}],
                "playlists": [{"name": "周杰伦精选"}]
              }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("发如雪", "周杰伦", "十一月的萧邦", "周杰伦精选"), names)
    }

    @Test
    fun `netease suggest ignores error payload`() {
        assertEquals(emptyList<String>(), NetEaseProvider().parseSearchSuggestions("""{"code":400,"msg":"参数错误"}"""))
    }

    @Test
    fun `qq smartbox uses song name and singer fields`() {
        val names = QQProvider().parseSearchSuggestions(
            """
            {
              "code": 0,
              "data": {
                "song": {"itemlist": [{"name": "发如雪", "singer": "周杰伦"}]},
                "singer": {"itemlist": [{"name": "周杰伦"}]},
                "album": {"itemlist": [{"name": "十一月的萧邦"}]}
              }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("发如雪", "周杰伦", "十一月的萧邦"), names)
    }

    @Test
    fun `qq smartbox ignores non-zero code`() {
        assertEquals(emptyList<String>(), QQProvider().parseSearchSuggestions("""{"code":-1,"data":{}}"""))
    }

    @Test
    fun `soda sug reads suggestion field and keeps legacy fallbacks`() {
        val names = parseSodaSearchSuggestions(
            """
            {
              "sugs": [
                {"suggestion": "发如雪", "content_type": "track"},
                {"suggestion": "发如雪(杰伦)"},
                {"content": "旧字段"}
              ]
            }
            """.trimIndent(),
        )

        assertEquals(listOf("发如雪", "发如雪(杰伦)", "旧字段"), names)
    }

    @Test
    fun `soda hot words read keyword field`() {
        val words = parseSodaHotKeywords(
            """
            {
              "suggest_words": [
                {"keyword": "恋人", "type": "track"},
                {"keyword": "演员"},
                {"word": "旧字段"}
              ]
            }
            """.trimIndent(),
        )

        assertEquals(listOf("恋人", "演员", "旧字段"), words)
    }
}
