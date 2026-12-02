plugins {
    id("com.android.application")
}

val ciVersionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1
val ciVersionName = (project.findProperty("appVersionName") as String?) ?: "1.0.$ciVersionCode"

android {
    namespace = "com.personal.utility"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.personal.wanexus"
        minSdk = 26
        targetSdk = 36
        versionCode = ciVersionCode
        versionName = ciVersionName
    }

    signingConfigs {
        getByName("debug") {
            val customKs = (project.findProperty("debugKeystorePath") as String?)
                ?.takeIf { it.isNotBlank() }
            storeFile = if (customKs != null) {
                file(customKs)
            } else {
                file("${System.getProperty("user.home")}/.android/debug.keystore")
            }
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(files("libs/whatsmeow.aar"))
}
