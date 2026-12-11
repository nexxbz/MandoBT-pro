plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Los pasa GitHub Actions: número de build (para las actualizaciones) y nombre del repo.
val buildNumber = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
val githubRepo = (project.findProperty("githubRepo") as String?) ?: "nexxbz/MandoBT-pro"

android {
    namespace = "com.mandobt"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mandobt.pro"
        minSdk = 28            // Android 9: primera versión con BluetoothHidDevice
        targetSdk = 34
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField("String", "GITHUB_REPO", "\"$githubRepo\"")
    }

    // Misma firma en todos los builds: así Android acepta instalar la actualización encima.
    val localKeystore = file("debug.keystore")
    val rootKeystore = file("${rootDir}/debug.keystore")
    val activeKeystore = when {
        localKeystore.exists() -> localKeystore
        rootKeystore.exists() -> rootKeystore
        else -> null
    }
    signingConfigs {
        if (activeKeystore != null) {
            create("debugConfig") {
                storeFile = activeKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }
    buildTypes {
        debug {
            if (activeKeystore != null) {
                signingConfig = signingConfigs.getByName("debugConfig")
            }
        }
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
