package com.arend.freedom.core

/**
 * The "contract" that turns any Android app into a Freedom app.
 *
 * To appear in the Freedom menu, an app declares an activity with:
 *
 * ```xml
 * <activity android:name=".MainActivity" android:exported="true">
 *     <intent-filter>
 *         <action android:name="com.arend.freedom.action.APP" />
 *         <category android:name="android.intent.category.DEFAULT" />
 *     </intent-filter>
 *     <meta-data android:name="com.arend.freedom.CATEGORY" android:value="system" />
 * </activity>
 * ```
 *
 * Third-party apps can do the same: Freedom is open by design.
 */
object FreedomContract {
    const val ACTION_APP = "com.arend.freedom.action.APP"
    const val META_CATEGORY = "com.arend.freedom.CATEGORY"

    /** Prefix of the official apps' package names. */
    const val OFFICIAL_PREFIX = "com.arend.freedom."

    /** Any installed app whose package starts with this is listed automatically. */
    const val AUTO_PREFIX = "com.arend."

    const val PKG_LAUNCHER = "com.arend.freedom.launcher"
    const val PKG_TERMINAL = "com.arend.freedom.terminal"
    const val PKG_SETTINGS = "com.arend.freedom.settings"
    const val PKG_FILES = "com.arend.freedom.tools.files"
    const val PKG_EDITOR = "com.arend.freedom.tools.editor"
    const val PKG_FIND = "com.arend.freedom.tools.find"
    const val PKG_WEBAPP = "com.arend.freedom.tools.webapp"
    const val ACT_WEBAPP = "com.arend.freedom.tools.webapp.MainActivity"

    /** Deep links used by the launcher's universal search. */
    const val EXTRA_SETTINGS_SCREEN = "com.arend.freedom.settings.SCREEN"
    /** Boolean: open the store at its "My apps" tab (updates and uninstall). */
    const val EXTRA_STORE_MY_APPS = "com.arend.freedom.updater.MY_APPS"
    const val EXTRA_TERMINAL_COMMAND = "com.arend.freedom.terminal.COMMAND"
    const val EXTRA_FILES_PATH = "com.arend.freedom.files.PATH"
    const val EXTRA_EDITOR_PATH = "com.arend.freedom.editor.PATH"
    const val EXTRA_FIND_PATH = "com.arend.freedom.find.PATH"
    const val EXTRA_WEBAPP_URL = "com.arend.freedom.webapp.URL"
}

/** Menu categories, inspired by the classic pentest-distro menu layout. */
enum class FreedomCategory(val id: String) {
    INFO_GATHERING("info_gathering"),
    WEB("web"),
    PASSWORDS("passwords"),
    WIRELESS("wireless"),
    NETWORK("network"),
    UTILITIES("utilities"),
    SYSTEM("system"),

    /** The user's saved web apps, each opening in the WebApp tool. */
    WEBAPPS("webapps"),
    OTHER("other"),

    /** Regular Android apps the user added to the menu (Termux, browser…). */
    ANDROID("android");

    companion object {
        fun fromId(id: String?): FreedomCategory =
            entries.firstOrNull { it.id == id } ?: OTHER
    }
}

/** Localized name of a category (English / Portuguese). */
fun FreedomCategory.labelRes(): Int = when (this) {
    FreedomCategory.INFO_GATHERING -> R.string.cat_info_gathering
    FreedomCategory.WEB -> R.string.cat_web
    FreedomCategory.PASSWORDS -> R.string.cat_passwords
    FreedomCategory.WIRELESS -> R.string.cat_wireless
    FreedomCategory.NETWORK -> R.string.cat_network
    FreedomCategory.UTILITIES -> R.string.cat_utilities
    FreedomCategory.SYSTEM -> R.string.cat_system
    FreedomCategory.WEBAPPS -> R.string.cat_webapps
    FreedomCategory.OTHER -> R.string.cat_other
    FreedomCategory.ANDROID -> R.string.cat_android
}
