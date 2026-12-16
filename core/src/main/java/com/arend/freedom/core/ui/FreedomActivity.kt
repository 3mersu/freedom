package com.arend.freedom.core.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arend.freedom.core.FreedomLocale
import com.arend.freedom.core.enterImmersive
import com.arend.freedom.core.theme.FreedomColors
import com.arend.freedom.core.theme.FreedomTheme
import com.arend.freedom.core.theme.FreedomThemes

/**
 * Base activity for Freedom apps: Freedom language, active theme and hidden system bars.
 * Call [setFreedomContent] in onCreate instead of setContent.
 */
open class FreedomActivity : ComponentActivity() {
    private var appliedLanguage = FreedomLocale.SYSTEM
    protected var freedomColors by mutableStateOf<FreedomColors>(FreedomThemes.Eagle)

    override fun attachBaseContext(newBase: Context) {
        appliedLanguage = FreedomLocale.current()
        super.attachBaseContext(FreedomLocale.wrap(newBase))
    }

    protected fun setFreedomContent(content: @Composable () -> Unit) {
        freedomColors = FreedomThemes.active()
        setContent { FreedomTheme(freedomColors, content) }
    }

    override fun onResume() {
        super.onResume()
        if (FreedomLocale.current() != appliedLanguage) { recreate(); return }
        enterImmersive()
        freedomColors = FreedomThemes.active()
    }
}
