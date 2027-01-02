pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "freedom"

include(":core")
include(":launcher")
include(":terminal")
include(":settings")
include(":installer")
include(":tools:hash")
include(":tools:sqlite")
include(":tools:encoder")
include(":tools:bruteforce")
include(":tools:portscanner")
include(":tools:netinfo")
include(":tools:dnswhois")
include(":tools:nfc")
include(":tools:bluetooth")
include(":tools:wifi")
include(":tools:vpn")
include(":tools:exif")
include(":tools:stego")
include(":tools:wordlist")
include(":tools:editor")
include(":tools:files")
include(":tools:webapp")
include(":tools:usbwriter")
include(":tools:scanner")
include(":tools:vault")
include(":tools:webaudit")
include(":updater")
include(":tools:find")
include(":tools:devweb")
include(":tools:dirbuster")
include(":tools:netcat")
include(":tools:apkanalyzer")
