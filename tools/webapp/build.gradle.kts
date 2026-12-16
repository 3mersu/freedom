plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.arend.freedom.tools.webapp"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.arend.freedom.tools.webapp"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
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
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
