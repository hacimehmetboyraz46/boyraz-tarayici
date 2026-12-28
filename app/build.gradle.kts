plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val runNumber = 9999

android {
    namespace = "com.boyraz.tarayici"
    compileSdk = (findProperty("sdk")?.toString() ?: "37").toInt()

    defaultConfig {
        applicationId = "com.boyraz.tarayici"
        minSdk = 26
        targetSdk = 35
        versionCode = runNumber
        versionName = "1.$runNumber"
        externalNativeBuild {
            cmake { abiFilters("x86_64", "x86", "armeabi-v7a") }
        }
    }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }

    signingConfigs {
        getByName("debug") { storeFile = file("/tmp/deneme.p12"); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" }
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
        debug { }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("x86_64", "x86", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    // Reklam kuralları sıkıştırılmadan paketlenir: belleğe açılmadan doğrudan okunur.
    androidResources { noCompress += "bin" }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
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
    implementation("org.mozilla.geckoview:geckoview:" + (findProperty("motor") ?: "162.+"))
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}
