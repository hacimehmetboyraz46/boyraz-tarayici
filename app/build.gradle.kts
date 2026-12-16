plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.boyraz.tarayici"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.boyraz.tarayici"
        minSdk = 26
        targetSdk = 35
        versionCode = runNumber
        versionName = "1.$runNumber"
    }

    signingConfigs {
        create("boyraz") {
            // Anahtar dosyası depoda şifreli durur; şifre yalnızca GitHub Secrets'ta (IMZA_SIFRESI).
            val sifre = System.getenv("IMZA_SIFRESI") ?: ""
            storeFile = file("imza.p12")
            storeType = "PKCS12"
            storePassword = sifre
            keyAlias = "boyraz"
            keyPassword = sifre
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("boyraz")
        }
        debug {
            signingConfig = signingConfigs.getByName("boyraz")
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview:152.+")
}
