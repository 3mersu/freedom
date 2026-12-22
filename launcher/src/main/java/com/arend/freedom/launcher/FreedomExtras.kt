package com.arend.freedom.launcher

import com.arend.freedom.core.FreedomStorage

/** Optional launcher switches, kept in Freedom/config and changed in Settings. */
object FreedomExtras {
    /** Lock screen (Freedom/config/lockscreen: on|off, off by default). */
    fun lockEnabled() = FreedomStorage.readConfig("lockscreen") == "on"

    /** Open apps next to the favorites in the taskbar (Freedom/config/taskbar_running: on|off, off by default). */
    fun showRunning() = FreedomStorage.readConfig("taskbar_running") == "on"
}
