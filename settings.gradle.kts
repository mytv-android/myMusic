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
        maven("https://jitpack.io")
    }
}

rootProject.name = "myMusic"
include(":app")
include(":baselineprofile")
include(":lib-decoder-flac")
include(":lib-separation")
include(":lib-decoder-ape")
include(":lib-decoder-ffmpeg")
include(":lib-runtime-lx")
