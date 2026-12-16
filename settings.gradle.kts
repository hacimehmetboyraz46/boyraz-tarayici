pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://maven.mozilla.org/maven2/") }
        // YouTube bilgi çekici (NewPipe Extractor) yalnızca JitPack'te.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.teamnewpipe"); includeGroup("com.github.TeamNewPipe") }
        }
    }
}
rootProject.name = "BoyrazTarayici"
include(":app")
