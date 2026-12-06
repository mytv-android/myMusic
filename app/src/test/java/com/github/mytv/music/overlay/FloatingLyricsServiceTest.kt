package com.github.mytv.music.overlay

import android.os.Looper
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowSettings

/** 保留真实应用身份和设置，仅跳过与悬浮服务无关的播放、网络和后台调度初始化。 */
@Implements(MyMusicApp::class)
class LyricsTestApplicationShadow : org.robolectric.shadows.ShadowApplication() {
    @RealObject
    private lateinit var app: MyMusicApp

    @Implementation
    fun onCreate() {
        app.settings = SettingsStore(app)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34], manifest = Config.NONE, application = MyMusicApp::class,
    shadows = [LyricsTestApplicationShadow::class],
)
class FloatingLyricsServiceTest {
    private lateinit var app: MyMusicApp
    private lateinit var service: ServiceController<FloatingLyricsService>
    private val dispatcher = UnconfinedTestDispatcher()
    private var destroyed = false

    @Before
    fun startWithAnAttachedOverlay() {
        // 每个用例使用自己的主调度器，避免协程缓存上一个 Robolectric 沙箱的 Looper。
        Dispatchers.setMain(dispatcher)
        app = RuntimeEnvironment.getApplication() as MyMusicApp
        ShadowSettings.setCanDrawOverlays(true)
        runBlocking { app.settings.floatingLyricsEnabled(true) }
        service = Robolectric.buildService(FloatingLyricsService::class.java)
        assertTrue(service.get().application === app)
        service.create().startCommand(0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("撤权前悬浮窗已实际挂载", FloatingLyricsService.overlayAttached.value)
    }

    @After
    fun tearDown() {
        if (::service.isInitialized && !destroyed) service.destroy()
        if (::app.isInitialized) app.appScope.cancel()
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    @Test
    fun normalDestructionImmediatelyDetachesTheActualOverlay() {
        val windowManager = app.getSystemService(android.view.WindowManager::class.java)
        val windows = (shadowOf(windowManager) as org.robolectric.shadows.ShadowWindowManagerImpl).views.toList()
        assertTrue(windows.any { it.isAttachedToWindow })
        destroyService()
        assertFalse(FloatingLyricsService.overlayAttached.value)
        assertTrue(windows.none { it.isAttachedToWindow })
    }

    @Test
    fun foregroundSyncBeforePermissionPollSavesOffAfterServiceDestruction() {
        revokePermission()
        // 不推进轮询时钟，直接走 ViewModel 回前台时调用的入口。
        assertTrue(FloatingLyricsService.sync(app, enabled = true))
        assertStopRequested()
        destroyService()
        assertRevocationReconciled()
    }

    @Test
    fun runningServicePermissionPollSavesOffAfterServiceDestruction() {
        revokePermission()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1_001))
        dispatcher.scheduler.advanceTimeBy(1_001)
        dispatcher.scheduler.runCurrent()
        assertStopRequested()
        destroyService()
        assertRevocationReconciled()
    }

    @Test
    fun serviceStartPermissionBranchSavesOffAfterServiceDestruction() {
        revokePermission()
        service.startCommand(0, 2)
        assertStopRequested()
        destroyService()
        assertRevocationReconciled()
    }

    private fun revokePermission() {
        ShadowSettings.setCanDrawOverlays(false)
        assertFalse(FloatingLyricsService.hasPermission(app))
        assertFalse(FloatingLyricsService.hasPermission(service.get()))
    }

    private fun assertStopRequested() {
        assertFalse(FloatingLyricsService.overlayAttached.value)
        assertEquals(FloatingLyricsService::class.java.name, shadowOf(app).nextStoppedService?.component?.className)
    }

    private fun destroyService() {
        // 销毁服务再等待 DataStore，确保回写不依赖已经取消的服务作用域。
        service.destroy()
        destroyed = true
    }

    private fun assertRevocationReconciled() {
        assertFalse(FloatingLyricsService.overlayAttached.value)
        runBlocking {
            withTimeout(5_000) {
                while (true) {
                    dispatcher.scheduler.runCurrent()
                    if (!app.settings.state.first().floatingLyricsEnabled) break
                    delay(10)
                }
            }
        }
        dispatcher.scheduler.runCurrent()
    }
}
