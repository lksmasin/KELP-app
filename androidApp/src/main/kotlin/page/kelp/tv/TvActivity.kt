package page.kelp.tv

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import page.kelp.DistributionBootstrap
import page.kelp.core.diagnostics.installKelpCrashReporter
import page.kelp.core.platform.AndroidAppContextHolder
import page.kelp.core.platform.PlatformRuntimeHints
import page.kelp.core.storage.AndroidSqlDriverContext
import page.kelp.ui.KelpAppController

/**
 * Dedicated Android TV Leanback Activity (`android.intent.category.LEANBACK_LAUNCHER`).
 * Completely detached from the mobile/desktop UI, enforcing landscape 10-foot immersive mode
 * and launching [KelpTvRootApp].
 */
class TvActivity : ComponentActivity() {
    private var appController: KelpAppController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidSqlDriverContext.appContext = applicationContext
        AndroidAppContextHolder.filesDirPath = applicationContext.filesDir.absolutePath
        PlatformRuntimeHints.devicePlatformKindOverride = "ANDROID_TV"
        DistributionBootstrap.init()
        installKelpCrashReporter()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        setContent {
            val controller = remember {
                KelpAppController().also { appController = it }
            }
            DisposableEffect(controller) {
                onDispose {
                    appController = null
                    controller.dispose()
                }
            }
            KelpTvRootApp(
                controller = controller,
                onExitApp = {
                    if (controller.activeStream.value != null && controller.activeLiveSession.value == null) {
                        controller.saveCurrentPlaybackProgress(periodic = false)
                    }
                    controller.dispose()
                    finishAffinity()
                }
            )
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        TvScreensaverActivityTracker.notifyInteraction()
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        TvScreensaverActivityTracker.notifyInteraction()
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        TvScreensaverActivityTracker.notifyInteraction()
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        TvScreensaverActivityTracker.onWindowFocusChanged(hasFocus)
    }

    override fun onResume() {
        super.onResume()
        TvScreensaverActivityTracker.onActivityResumed(true)
    }

    override fun onPause() {
        TvScreensaverActivityTracker.onActivityResumed(false)
        super.onPause()
    }

    override fun onStop() {
        appController?.let { ctrl ->
            if (ctrl.activeStream.value != null) {
                if (ctrl.activeLiveSession.value == null) {
                    ctrl.saveCurrentPlaybackProgress(periodic = false)
                }
                ctrl.playerBackend.pause()
            }
        }
        super.onStop()
    }
}
