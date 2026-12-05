rootProject.name = "pj-suzukiscope"

pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

include(":core")
include(":ui")
include(":tools:probe") // laptop discovery CLI, see tools/probe/README.md
include(":androidApp") // requires Android SDK (ANDROID_HOME) + Android Studio to build
