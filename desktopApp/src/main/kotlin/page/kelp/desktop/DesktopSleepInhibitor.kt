package page.kelp.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private interface Kernel32SleepLib : Library {
    fun SetThreadExecutionState(esFlags: Int): Int

    companion object {
        const val ES_CONTINUOUS: Int = 0x80000000.toInt()
        const val ES_SYSTEM_REQUIRED: Int = 0x00000001
        const val ES_DISPLAY_REQUIRED: Int = 0x00000002

        val INSTANCE: Kernel32SleepLib? by lazy {
            runCatching { Native.load("kernel32", Kernel32SleepLib::class.java) }.getOrNull()
        }
    }
}

/**
 * Prevents OS display sleep and screensaver activation during active video playback on
 * Windows (`SetThreadExecutionState`) and Linux (`org.freedesktop.ScreenSaver` / `xdg-screensaver`).
 */
class DesktopSleepInhibitor {
    private val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    private val isLinux = System.getProperty("os.name").orEmpty().lowercase().contains("linux")
    private val active = AtomicBoolean(false)
    private val disposed = AtomicBoolean(false)
    @Volatile
    private var linuxThread: Thread? = null

    fun setInhibited(inhibit: Boolean) {
        if (disposed.get()) return
        val changed = active.getAndSet(inhibit) != inhibit
        if (!changed) return

        if (isWindows) {
            val flags = if (inhibit) {
                Kernel32SleepLib.ES_CONTINUOUS or
                    Kernel32SleepLib.ES_DISPLAY_REQUIRED or
                    Kernel32SleepLib.ES_SYSTEM_REQUIRED
            } else {
                Kernel32SleepLib.ES_CONTINUOUS
            }
            runCatching { Kernel32SleepLib.INSTANCE?.SetThreadExecutionState(flags) }
        } else if (isLinux) {
            if (inhibit) {
                startLinuxHeartbeat()
            } else {
                stopLinuxHeartbeat()
            }
        }
    }

    private fun startLinuxHeartbeat() {
        stopLinuxHeartbeat()
        val t = Thread({
            while (active.get() && !disposed.get() && !Thread.currentThread().isInterrupted) {
                pokeLinuxScreensaver()
                try {
                    Thread.sleep(45_000L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "kelp-linux-sleep-inhibitor").apply {
            isDaemon = true
            start()
        }
        linuxThread = t
    }

    private fun stopLinuxHeartbeat() {
        linuxThread?.interrupt()
        linuxThread = null
    }

    private fun pokeLinuxScreensaver() {
        val gdbusOk = runQuickProcess(
            listOf(
                "gdbus", "call", "--session",
                "--dest", "org.freedesktop.ScreenSaver",
                "--object-path", "/org/freedesktop/ScreenSaver",
                "--method", "org.freedesktop.ScreenSaver.SimulateUserActivity"
            )
        )
        if (!gdbusOk) {
            runQuickProcess(listOf("xdg-screensaver", "reset"))
        }
    }

    private fun runQuickProcess(cmd: List<String>): Boolean = runCatching {
        val proc = ProcessBuilder(cmd)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val finished = proc.waitFor(2, TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
            false
        } else {
            proc.exitValue() == 0
        }
    }.getOrDefault(false)

    fun dispose() {
        if (disposed.getAndSet(true)) return
        active.set(false)
        stopLinuxHeartbeat()
        if (isWindows) {
            runCatching { Kernel32SleepLib.INSTANCE?.SetThreadExecutionState(Kernel32SleepLib.ES_CONTINUOUS) }
        }
    }
}
