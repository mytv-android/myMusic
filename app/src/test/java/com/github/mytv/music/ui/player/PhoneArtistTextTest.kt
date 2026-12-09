package com.github.mytv.music.ui.player

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import com.github.mytv.music.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneArtistTextTest {
    @Test
    fun eachNameLinksSeparatelyWithoutChangingTheOriginalText() {
        val song = Song(id = "1", source = "netease", artist = "いよわ、初音ミク feat. Simon & Garfunkel / 未知歌手")
        val opened = mutableListOf<Pair<String, Song>>()
        val text = phoneArtistText(song, { song }) { name, track -> opened += name to track }
        val links = text.getLinkAnnotations(0, text.length)
        val names = listOf("いよわ", "初音ミク", "Simon & Garfunkel")

        assertEquals(song.artist, text.text)
        assertEquals(names, links.map { text.text.substring(it.start, it.end) })
        links.forEach { (it.item as LinkAnnotation.Clickable).click() }
        assertEquals(names.map { it to song }, opened)
    }

    @Test
    fun liveAndMissingArtistLabelsKeepTheirTextWithoutLinks() {
        val songs = listOf(
            Song(artist = "广播电台", extra = mapOf("live" to "1")),
            Song(artist = ""),
            Song(artist = " 未知歌手 / Various Artists "),
        )
        songs.forEach { song ->
            val text = phoneArtistText(song, { song }) { _, _ -> error("不应打开歌手") }
            assertEquals(song.artist, text.text)
            assertTrue(text.getLinkAnnotations(0, text.length).isEmpty())
        }
    }

    @Test
    fun onlyTheCurrentSongCanOpenItsArtistEvenWhenTheNamesMatch() {
        val previous = Song(id = "1", source = "qq", artist = "いよわ")
        val current = previous.copy(source = "netease")
        var active = previous
        val opened = mutableListOf<Pair<String, Song>>()
        val onOpen: (String, Song) -> Unit = { name, song -> opened += name to song }
        val previousLink = phoneArtistText(previous, { active }, onOpen).singleLink()

        active = current
        val fadingText = phoneArtistText(previous, { active }, onOpen)
        assertEquals(previous.artist, fadingText.text)
        assertTrue(fadingText.getLinkAnnotations(0, fadingText.length).isEmpty())
        previousLink.click()
        phoneArtistText(current, { active }, onOpen).singleLink().click()
        assertEquals(listOf("いよわ" to current), opened)
    }

    @Test
    fun bilibiliUploaderIsShownWithoutOpeningAsSinger() {
        val song = Song(
            id = "BV1|2",
            source = "bilibili",
            artist = "周杰伦",
            extra = mapOf("uploader" to "音乐投稿"),
        )
        val text = phoneArtistText(song, { song }) { _, _ -> error("UP 主不应作为歌手打开") }

        assertEquals("音乐投稿", text.text)
        assertTrue(text.getLinkAnnotations(0, text.length).isEmpty())
    }

    @Test
    fun bilibiliWithoutUploaderStillLinksTheParsedSinger() {
        val song = Song(id = "BV1|2", source = "bilibili", artist = "周杰伦")
        val opened = mutableListOf<Pair<String, Song>>()
        val text = phoneArtistText(song, { song }) { name, track -> opened += name to track }

        assertEquals("周杰伦", text.text)
        text.singleLink().click()
        assertEquals(listOf("周杰伦" to song), opened)
    }

    private fun AnnotatedString.singleLink() = getLinkAnnotations(0, length).single().item as LinkAnnotation.Clickable

    private fun LinkAnnotation.Clickable.click() = checkNotNull(linkInteractionListener).onClick(this)
}
