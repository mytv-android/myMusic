package com.github.mytv.music.overlay

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.core.view.allViews
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.android.asCoroutineDispatcher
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
import org.robolectric.shadows.ShadowToast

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
    fun overlayLockButtonLocksTheWindowAndStaysReachableAfterUnlocking() {
        // 设置写完后要回主线程改窗口；默认的 Unconfined 会在 DataStore 的线程上恢复。
        Dispatchers.setMain(Handler(Looper.getMainLooper()).asCoroutineDispatcher())
        val bar = overlayWindow()
        val lock = bar.allViews.single { it.contentDescription == "锁定桌面歌词" }
        assertFalse("按钮平时收起", lock.isShown)
        // 锁定 → 从别处解锁 → 再锁定，第二次也不用回应用。
        repeat(2) {
            bar.performClick()
            assertTrue("点一下歌词露出锁定按钮", lock.isShown)
            lock.performClick()
            awaitLocked(true)
            assertTrue("锁定后触摸穿透", untouchable(bar))
            assertFalse("锁定后收起按钮", lock.isShown)
            assertEquals("桌面歌词已锁定，可从系统媒体卡片解锁", ShadowToast.getTextOfLatestToast())
            assertTrue(runBlocking { app.settings.state.first().floatingLyricsLocked })

            runBlocking { app.settings.floatingLyricsLocked(false) }
            awaitLocked(false)
            assertFalse("解锁后恢复触摸", untouchable(bar))
        }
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

    private fun overlayWindow(): View {
        val windowManager = app.getSystemService(WindowManager::class.java)
        return (shadowOf(windowManager) as org.robolectric.shadows.ShadowWindowManagerImpl).views.single()
    }

    private fun untouchable(bar: View): Boolean =
        (bar.layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0

    private fun awaitLocked(value: Boolean) = runBlocking {
        withTimeout(5_000) {
            while (FloatingLyricsService.overlayLocked.value != value) {
                dispatcher.scheduler.runCurrent()
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }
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
