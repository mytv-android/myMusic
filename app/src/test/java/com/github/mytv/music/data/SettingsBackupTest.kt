package com.github.mytv.music.data

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], manifest = Config.NONE, application = Application::class)
class SettingsBackupTest {
    @Test
    fun encodeDecodeRoundTripsEveryPreferenceType() {
        val prefs = mutablePreferencesOf(
            booleanPreferencesKey("flag") to true,
            intPreferencesKey("count") to 42,
            longPreferencesKey("stamp") to 1234567890123L,
            floatPreferencesKey("speed") to 1.25f,
            stringPreferencesKey("theme") to "dark",
            stringSetPreferencesKey("tabs") to setOf("a", "b"),
            byteArrayPreferencesKey("blob") to byteArrayOf(1, 2, 3),
        )
        val raw = SettingsBackup.encode(prefs, exportedAt = 777L)
        val decoded = SettingsBackup.decode(raw)
        assertEquals(777L, decoded.exportedAt)
        val map = decoded.entries.toMap()
        assertEquals(7, map.size)
        assertEquals(true, map[booleanPreferencesKey("flag")])
        assertEquals(42, map[intPreferencesKey("count")])
        assertEquals(1234567890123L, map[longPreferencesKey("stamp")])
        assertEquals(1.25f, map[floatPreferencesKey("speed")])
        assertEquals("dark", map[stringPreferencesKey("theme")])
        assertEquals(setOf("a", "b"), map[stringSetPreferencesKey("tabs")])
        assertArrayEquals(byteArrayOf(1, 2, 3), map[byteArrayPreferencesKey("blob")] as ByteArray)
    }

    @Test
    fun storeRestoreOverwritesCurrentSettings() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = SettingsStore(context)
        store.theme("dark")
        store.playerVolume(70)
        store.saveWhileListening(true)
        store.cookie("netease", "MUSIC_U=abc")
        val backup = store.exportBackup()

        store.theme("light")
        store.playerVolume(20)
        store.saveWhileListening(false)
        store.cookie("netease", "")

        val count = store.importBackup(backup)
        assertTrue(count > 0)
        val restored = store.state.first()
        assertEquals("dark", restored.theme)
        assertEquals(70, restored.playerVolume)
        assertTrue(restored.saveWhileListening)
        assertEquals("MUSIC_U=abc", restored.cookies["netease"])
    }

    @Test
    fun backupFileIoRunsOffMainThread() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val mainThread = Looper.getMainLooper().thread
        assertEquals("Robolectric 用例线程应为主线程", mainThread, Thread.currentThread())
        val raw = SettingsBackup.encode(
            mutablePreferencesOf(stringPreferencesKey("theme") to "dark"),
            exportedAt = 777L,
        )

        val uri = Uri.parse("content://com.github.mytv.music.test/settings.json")
        val writeThreads = Collections.synchronizedList(mutableListOf<Thread>())
        val written = StringBuilder()
        shadowOf(context.contentResolver).registerOutputStream(
            uri,
            object : OutputStream() {
                override fun write(b: Int) {
                    writeThreads += Thread.currentThread()
                    written.append(b.toChar())
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    writeThreads += Thread.currentThread()
                    written.append(String(b, off, len, Charsets.UTF_8))
                }
            },
        )
        SettingsBackup.writeTo(context, uri, raw)
        assertEquals(raw, written.toString())
        assertTrue("写备份没有发生", writeThreads.isNotEmpty())
        assertTrue("写备份落在主线程", writeThreads.none { it === mainThread })

        val readThreads = Collections.synchronizedList(mutableListOf<Thread>())
        val bytes = raw.toByteArray(Charsets.UTF_8)
        shadowOf(context.contentResolver).registerInputStream(
            uri,
            object : InputStream() {
                private var index = 0

                override fun read(): Int {
                    readThreads += Thread.currentThread()
                    return if (index < bytes.size) bytes[index++].toInt() and 0xFF else -1
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    readThreads += Thread.currentThread()
                    if (index >= bytes.size) return -1
                    val count = minOf(len, bytes.size - index)
                    System.arraycopy(bytes, index, b, off, count)
                    index += count
                    return count
                }
            },
        )
        assertEquals(raw, SettingsBackup.readFrom(context, uri))
        assertTrue("读备份没有发生", readThreads.isNotEmpty())
        assertTrue("读备份落在主线程", readThreads.none { it === mainThread })
    }

    @Test
    fun rejectsForeignNewerAndBrokenFiles() {
        assertRejected("not json")
        assertRejected("{}")
        assertRejected("""{"app":"myMusic","kind":"playlist","version":1,"settings":{"theme":{"type":"string","value":"dark"}}}""")
        assertRejected("""{"app":"other","kind":"settings","version":1,"settings":{"theme":{"type":"string","value":"dark"}}}""")
        assertRejected("""{"app":"myMusic","kind":"settings","version":99,"settings":{"theme":{"type":"string","value":"dark"}}}""")
        assertRejected("""{"app":"myMusic","kind":"settings","version":1,"settings":{}}""")
    }

    private fun assertRejected(raw: String) {
        try {
            SettingsBackup.decode(raw)
            fail("应该拒绝这个文件：$raw")
        } catch (_: SettingsBackupException) {
        }
    }
}
