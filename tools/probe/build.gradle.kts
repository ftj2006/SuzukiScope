// Laptop-only discovery CLI: reads BCM/IPC/other CAN module tables through core's read-only
// module reads. Not part of the app. See tools/probe/README.md.
plugins {
    kotlin("jvm")
    application
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

application {
    mainClass.set("com.suzukiscope.probe.MainKt")
    applicationName = "probe"
}

tasks.test {
    useJUnitPlatform()
}
