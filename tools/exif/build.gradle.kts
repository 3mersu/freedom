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
    namespace = "com.arend.freedom.tools.exif"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.arend.freedom.tools.exif"
        minSdk = 24
        targetSdk = 36
        // Set by CI (number of commits that changed this app or core), so the installer
        // only updates apps that really changed. Local builds use 1.
        val build = freedomVersion("tools/exif")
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
}

dependencies {
    implementation(project(":core"))
    // Pure Java, no network: reads EXIF, GPS, maker notes, IPTC, XMP and ICC (JPEG, HEIC, PNG, WebP, TIFF, RAW).
    implementation("com.drewnoakes:metadata-extractor:2.22.0")
    testImplementation("junit:junit:4.13.2")
}
