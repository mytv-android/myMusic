package com.github.mytv.music.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalDeleteRulesTest {
    private val mediaUri = "content://media/external/audio/media/42"
    private val safUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fa.mp3"

    @Test
    fun missingFileOnlyForgetsRecord() {
        assertEquals(LocalDeleteRoute.Forget, LocalDeleteRules.route(LOCAL_ORIGIN_MEDIA, mediaUri, onDevice = false))
        assertEquals(LocalDeleteRoute.Forget, LocalDeleteRules.route("file:///storage/emulated/0/Music", "file:///storage/emulated/0/Music/a.mp3", onDevice = false))
        assertEquals(LocalDeleteRoute.Forget, LocalDeleteRules.route(LOCAL_ORIGIN_OPENED, "file:///data/user/0/app/files/opened/a.mp3", onDevice = false))
    }

    @Test
    fun mediaStoreGoesThroughSystemConfirm() {
        assertEquals(LocalDeleteRoute.Media, LocalDeleteRules.route(LOCAL_ORIGIN_MEDIA, mediaUri, onDevice = true))
    }

    @Test
    fun fileUrisDeleteDirectly() {
        assertEquals(LocalDeleteRoute.File, LocalDeleteRules.route("file:///storage/emulated/0/Music", "file:///storage/emulated/0/Music/a.mp3", onDevice = true))
        assertEquals(LocalDeleteRoute.File, LocalDeleteRules.route(LOCAL_ORIGIN_OPENED, "file:///data/user/0/app/files/opened/a.mp3", onDevice = true))
    }

    @Test
    fun safDocumentsUseDocumentProvider() {
        assertEquals(LocalDeleteRoute.Document, LocalDeleteRules.route("content://com.android.externalstorage.documents/tree/primary%3AMusic", safUri, onDevice = true))
    }
}
