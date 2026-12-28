package com.arend.freedom.tools.vpn

import android.content.Context
import com.arend.freedom.tools.vpn.engine.Credentials
import com.arend.freedom.tools.vpn.engine.Profile
import java.io.File

/** A saved .ovpn, with what the list shows. */
data class SavedProfile(val name: String, val server: String, val needsPassword: Boolean)

/** The imported files. They have private keys, so they stay in the app's own storage, out of reach of other apps. */
class ProfileStore(context: Context) {
    private val folder = File(context.filesDir, "profiles")
    private val settings = context.getSharedPreferences("vpn", Context.MODE_PRIVATE)

    fun list(): List<SavedProfile> = folder.listFiles { f -> f.extension == "ovpn" }.orEmpty().sortedBy { it.name.lowercase() }.mapNotNull { f ->
        runCatching { describe(f.nameWithoutExtension, Profile.parse(f.readText())) }.getOrNull()
    }

    private fun describe(name: String, p: Profile): SavedProfile {
        val first = p.remotes.first()
        return SavedProfile(name, "${first.host}:${first.port} ${if (first.tcp) "TCP" else "UDP"}", p.needsPassword && p.inlinePassword == null)
    }

    /** Checks the file and saves it. Importing the same name again replaces it, as with a renewed configuration. */
    fun add(fileName: String, text: String): SavedProfile {
        val saved = describe(cleanName(fileName), Profile.parse(text))
        folder.mkdirs()
        val temporary = File(folder, "import.tmp")
        temporary.writeText(text)
        check(temporary.renameTo(file(saved.name))) { "rename" }
        return saved
    }

    fun load(name: String): Profile? = file(name).takeIf { it.isFile }?.let { Profile.parse(it.readText()) }

    fun remove(name: String) {
        file(name).delete()
        settings.edit().remove("user:$name").remove("password:$name").apply { if (last == name) remove("last") }.apply()
    }

    /** The one that Android's "always-on VPN" connects. */
    var last: String?
        get() = settings.getString("last", null)
        set(value) = settings.edit().putString("last", value).apply()

    fun credentials(name: String): Credentials? {
        val user = settings.getString("user:$name", null) ?: return null
        return Credentials(user, settings.getString("password:$name", null) ?: return null)
    }

    fun saveCredentials(name: String, c: Credentials?) {
        settings.edit().putString("user:$name", c?.user).putString("password:$name", c?.password).apply()
    }

    private fun file(name: String) = File(folder, "${cleanName(name)}.ovpn")

    companion object {
        /** The file's name without the extension, and nothing that could point to another folder. */
        internal fun cleanName(name: String): String =
            name.trim().removeSuffix(".ovpn").replace(Regex("[^\\p{L}\\p{N} ._()@-]"), "_").trim('.', ' ').take(80).ifEmpty { "vpn" }
    }
}
