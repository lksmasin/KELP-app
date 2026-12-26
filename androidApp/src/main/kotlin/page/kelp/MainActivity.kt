package page.kelp

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import page.kelp.core.diagnostics.installKelpCrashReporter
import page.kelp.core.platform.AndroidAppContextHolder
import page.kelp.core.platform.PlatformRuntimeHints
import page.kelp.core.storage.AndroidSqlDriverContext
import page.kelp.tv.KelpTvRootApp
import page.kelp.tv.TvScreensaverActivityTracker
import page.kelp.ui.KelpAppController

/**
 * Primary Android Entry Activity launching the Native Android TV UI ([KelpTvRootApp]).
 */
class MainActivity : ComponentActivity() {
    private var appController: KelpAppController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidSqlDriverContext.appContext = applicationContext
        AndroidAppContextHolder.filesDirPath = applicationContext.filesDir.absolutePath
        PlatformRuntimeHints.devicePlatformKindOverride = "ANDROID_TV"
        DistributionBootstrap.init()
        installKelpCrashReporter()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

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

            LaunchedEffect(Unit) {
                val insetsController = WindowInsetsControllerCompat(window, window.decorView)
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                insetsController.hide(WindowInsetsCompat.Type.systemBars())
                insetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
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
