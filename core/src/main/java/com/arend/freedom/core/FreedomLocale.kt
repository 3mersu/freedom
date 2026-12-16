package com.arend.freedom.core

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Freedom-wide language (English / Portuguese), chosen in the installer or Settings and stored in
 * Freedom/config/language so every Freedom app follows it. "system" follows Android's language.
 *
 * Use in each activity:
 * ```
 * override fun attachBaseContext(newBase: Context) = super.attachBaseContext(FreedomLocale.wrap(newBase))
 * ```
 */
object FreedomLocale {
    const val SYSTEM = "system"
    val supported = listOf(SYSTEM, "en", "pt")

    fun current(): String = FreedomStorage.readConfig("language")?.takeIf { it in supported } ?: SYSTEM

    fun set(language: String): Boolean = FreedomStorage.writeConfig("language", language)

    fun wrap(base: Context): Context {
        val lang = current()
        if (lang == SYSTEM) return base
        val locale = Locale.forLanguageTag(lang)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(config)
    }
}
