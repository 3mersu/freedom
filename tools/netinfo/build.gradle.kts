import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/** Version of this app from build/versions.properties (written by CI), 1 for local builds. */
fun freedomVersion(module: String): Int {
    val f = rootProject.file("build/versions.properties")
    if (!f.isFile) return 1
    val p = Properties().apply { f.inputStream().use { load(it) } }
    return p.getProperty(module)?.toIntOrNull() ?: 1
}

android {
    namespace = "com.arend.freedom.tools.netinfo"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.arend.freedom.tools.netinfo"
        minSdk = 24
        // Not 36 like the other apps: from Android 13 on, only apps that target 31 or less can read the MAC
        // addresses of the devices on the network (see Neighbours.kt). Raising it takes those away.
        targetSdk = 31
        // Set by CI (number of commits that changed this app or core), so the installer
        // only updates apps that really changed. Local builds use 1.
        val build = freedomVersion("tools/netinfo")
        versionCode = build
        versionName = "${providers.gradleProperty("freedom.version").get()}.$build"
    }

    signingConfigs {
        // Shared development key, committed on purpose so every build (yours, CI, contributors)
        // can update the others. Replace with a private key (GitHub secrets) for official releases.
        create("freedomDev") {
            storeFile = rootProject.file("keystore/freedom-dev.jks")
            storePassword = "freedom"
            keyAlias = "freedom"
            keyPassword = "freedom"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("freedomDev")
        }
        release {
            // R8: smaller, faster APKs (matters on older phones).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("freedomDev")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    // makers.txt, who owns each MAC prefix, is shared with the Bluetooth Scanner, which has the script
    // that updates it. The other lists there are only about Bluetooth.
    sourceSets["main"].assets.directories += "../bluetooth/src/main/assets"
    androidResources {
        ignoreAssetsPatterns += listOf("!companies.txt", "!uuids.txt")
    }
    lint {
        // Only matters on Google Play; see targetSdk.
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
}
