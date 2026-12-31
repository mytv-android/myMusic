package com.github.mytv.music.overlay

import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowMetrics
import com.github.mytv.music.data.PlaybackIslandMode
import com.github.mytv.music.data.Song
import com.github.mytv.music.widget.PlaybackSnapshot
import com.github.mytv.music.widget.WidgetHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** 记下播放岛交给窗口管理器的落点，以及服务让窗口重排了几次。 */
@Implements(className = "android.view.WindowManagerImpl")
open class RecordingWindowManagerShadow : ShadowWindowManagerImpl() {
    /** 播放岛的 LayoutParams；服务改的是同一个对象，随时能读到当前落点。 */
    var overlayParams: WindowManager.LayoutParams? = null
    var relayouts = 0

    @RealObject
    private lateinit var realObject: Any

    @Implementation
    override fun addView(view: View, params: ViewGroup.LayoutParams) {
        overlayParams = params as WindowManager.LayoutParams
        super.addView(view, params)
    }

    @Implementation
    fun updateViewLayout(view: View, params: ViewGroup.LayoutParams) {
        relayouts++
        Shadow.directlyOn<Any>(
            realObject, "android.view.WindowManagerImpl", "updateViewLayout",
            ClassParameter.from(View::class.java, view),
            ClassParameter.from(ViewGroup.LayoutParams::class.java, params),
        )
    }
}

/** 小米平板这类设备：状态栏比默认的 24dp 高，真实值只在屏幕级 WindowMetrics 里。 */
@Implements(className = "android.view.WindowManagerImpl")
class TabletStatusBarWindowManagerShadow : RecordingWindowManagerShadow() {
    /** 整块屏幕当前的状态栏高度；全屏应用把状态栏藏起来时系统报 0。 */
    var statusBarTop = STATUS_BAR

    @Implementation
    fun getCurrentWindowMetrics(): WindowMetrics = WindowMetrics(
        Rect(0, 0, 3200, 2136),
        WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, statusBarTop, 0, 0))
            .build(),
        2.75f,
    )

    companion object {
        /** issue #196 录屏里两个落点（25px ↔ 82px）反推出来的状态栏高度。 */
        const val STATUS_BAR = 91
    }
}

/** 以「始终悬浮」挂上一个正在播放的播放岛。 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class FloatingIslandFixture {
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var controller: ServiceController<PlaybackIslandService>
    protected lateinit var overlay: View
    protected lateinit var managerShadow: RecordingWindowManagerShadow
    protected val params: WindowManager.LayoutParams
        get() = checkNotNull(managerShadow.overlayParams) { "播放岛没有挂到窗口上" }

    @Before
    fun attachTheFloatingIsland() {
        // 每个用例使用自己的主调度器，避免协程缓存上一个 Robolectric 沙箱的 Looper。
        Dispatchers.setMain(dispatcher)
        ShadowSettings.setCanDrawOverlays(true)
        WidgetHub.playback.value = snapshot()
        val app = RuntimeEnvironment.getApplication()
        assertTrue(PlaybackIslandService.sync(app, PlaybackIslandMode.AlwaysFloating))
        controller = Robolectric.buildService(PlaybackIslandService::class.java, shadowOf(app).nextStartedService)
            .create()
        controller.startCommand(0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        val manager = controller.get().getSystemService(WindowManager::class.java)
        managerShadow = shadowOf(manager) as RecordingWindowManagerShadow
        overlay = managerShadow.views.single { it.isAttachedToWindow }
    }

    @After
    fun detach() {
        if (::controller.isInitialized) controller.destroy()
        WidgetHub.playback.value = null
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    private fun snapshot() = PlaybackSnapshot(
        song = Song(id = "1", name = "Something", artist = "周深", cover = "", source = "qq"),
        index = 0,
        queueSize = 3,
        playing = true,
        live = false,
        positionMs = 17_000L,
        anchorAt = 100L,
        durationMs = 215_000L,
        hasPrevious = true,
        hasNext = true,
    )
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, shadows = [TabletStatusBarWindowManagerShadow::class])
class PlaybackIslandServiceTest : FloatingIslandFixture() {
    @Test
    fun islandSitsBelowTheRealStatusBarFromTheFirstFrame() {
        // Robolectric 默认 mdpi：91px 状态栏 + 6dp
        assertEquals(97, params.y)
    }

    @Test
    fun insetsHandedToTheWindowItselfNeverMoveTheIsland() {
        val settledRelayouts = managerShadow.relayouts
        // 系统给某个窗口的 insets 是按它当前所在位置算的：在状态栏下方读到 0，压到状态栏后读到重叠的高度。
        // 照它定位就会每帧换一个位置，这里照录屏里那两个落点各自读到的值交替派发。
        listOf(0, 66, 9, 0, 66, 9).forEach { top ->
            handTheWindowItsOwnInsets(top)
            assertEquals(97, params.y)
        }
        // 位置没变就不该再动窗口：每动一次系统又会派发一轮 insets
        assertEquals(settledRelayouts, managerShadow.relayouts)
    }

    @Test
    fun islandFollowsTheScreenWhenTheStatusBarHidesAndReturns() {
        val screen = managerShadow as TabletStatusBarWindowManagerShadow
        // 全屏应用把状态栏藏起来：照屏幕级数值上移到离顶 6dp
        screen.statusBarTop = 0
        handTheWindowItsOwnInsets(top = 0)
        assertEquals(6, params.y)
        // 状态栏回来。此刻窗口自己读到的 insets 是重叠的那一截，不能拿它定位
        screen.statusBarTop = TabletStatusBarWindowManagerShadow.STATUS_BAR
        handTheWindowItsOwnInsets(top = 66)
        assertEquals(97, params.y)
    }

    private fun handTheWindowItsOwnInsets(top: Int) {
        overlay.dispatchApplyWindowInsets(
            WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, top, 0, 0))
                .build(),
        )
        shadowOf(Looper.getMainLooper()).idle()
    }
}

/** Android 11 以前没有屏幕级 WindowMetrics，走框架的状态栏高度资源。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23], manifest = Config.NONE, shadows = [RecordingWindowManagerShadow::class])
class PlaybackIslandServiceLegacyTest : FloatingIslandFixture() {
    @Test
    fun beforeWindowMetricsTheFrameworkStatusBarHeightIsUsed() {
        // 框架的 status_bar_height 是 24dp，mdpi 下即 24px
        assertEquals(30, params.y)
    }
}
