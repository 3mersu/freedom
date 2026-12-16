package com.arend.freedom.launcher

import com.arend.freedom.core.FreedomStorage

/** Optional lock screen switch (Freedom/config/lockscreen: on|off, off by default). */
object FreedomExtras {
    fun lockEnabled() = FreedomStorage.readConfig("lockscreen") == "on"
}
