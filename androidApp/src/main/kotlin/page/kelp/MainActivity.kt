package page.kelp

import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import page.kelp.core.platform.AndroidAppContextHolder
import page.kelp.core.storage.AndroidSqlDriverContext
import page.kelp.mobile.KelpMobileRootApp
import page.kelp.tv.KelpTvRootApp
import page.kelp.ui.KelpAppController

/**
 * Primary Android Entry Activity.
 * Automatically detects Android TV (`FEATURE_LEANBACK` / `UI_MODE_TYPE_TELEVISION`) vs Android Mobile/Tablet:
 * - On Android TV (or when `tvModeEnabled` is active): launches the completely detached [KelpTvRootApp] (`page.kelp.tv`).
 * - On Android Mobile/Tablet: launches the native Material 3 [KelpMobileRootApp] (`page.kelp.mobile`).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidSqlDriverContext.appContext = applicationContext
        AndroidAppContextHolder.filesDirPath = applicationContext.filesDir.absolutePath
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val isHardwareAndroidTv = isRunningOnAndroidTv(this)

        setContent {
            val controller = remember {
                KelpAppController().also { ctrl ->
                    ctrl.updateSettings { it.copy(tvModeEnabled = isHardwareAndroidTv) }
                }
            }

            val settings by controller.appSettings.collectAsState()
            val activeStream by controller.activeStream.collectAsState()
            val useTvUi = isHardwareAndroidTv || settings.tvModeEnabled

            LaunchedEffect(useTvUi, activeStream != null) {
                val insetsController = WindowInsetsControllerCompat(window, window.decorView)
                if (useTvUi || activeStream != null) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    insetsController.hide(WindowInsetsCompat.Type.systemBars())
                    insetsController.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            if (useTvUi) {
                KelpTvRootApp(controller = controller)
            } else {
                KelpMobileRootApp(controller = controller)
            }
        }
    }

    companion object {
        fun isRunningOnAndroidTv(context: Context): Boolean {
            val pm = context.packageManager
            if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return true
            val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        }
    }
}
