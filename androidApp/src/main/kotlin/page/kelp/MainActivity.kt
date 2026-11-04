package page.kelp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import page.kelp.core.platform.AndroidAppContextHolder
import page.kelp.core.storage.AndroidSqlDriverContext
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpRootScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidSqlDriverContext.appContext = applicationContext
        AndroidAppContextHolder.filesDirPath = applicationContext.filesDir.absolutePath
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val controller = remember { KelpAppController() }
            KelpRootScreen(controller = controller)
        }
    }
}
