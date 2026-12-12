plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
    id("com.android.library")
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    androidTarget {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(project(":core"))
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.runtime)
                implementation(compose.ui)
                implementation("androidx.compose.material:material-icons-extended:1.7.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
            }
        }
        val commonTest by getting {
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
                implementation(kotlin("test"))
            }
        }
        val jvmMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
            }
        }
        val androidMain by getting {
            dependencies {}
        }
    }
}

android {
    namespace = "com.suzukiscope.ui"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Pictures of the screens (see ScreenPictures): only drawn when asked for with -Pscreens.
tasks.withType<Test>().configureEach {
    if (providers.gradleProperty("screens").isPresent) {
        systemProperty("screens.dir", layout.buildDirectory.dir("screens").get().asFile.path)
        outputs.upToDateWhen { false }
        testLogging.showStandardStreams = true
    }
}

// The icons library drags in Google's older desktop copies of Compose, which clash with JetBrains' when a screen is
// drawn on this machine. Only the desktop tests are affected; the Android app uses Google's own.
configurations.matching { it.name == "jvmTestRuntimeClasspath" }.configureEach {
    exclude(group = "androidx.compose.ui")
    exclude(group = "androidx.compose.runtime")
}
