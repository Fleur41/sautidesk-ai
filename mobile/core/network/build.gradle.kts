import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Plain Kotlin, so the tests run without Android.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
    api(libs.okhttp) // Part of SautiDeskApi's constructor.
    implementation(libs.serialization.json)
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    testImplementation(libs.mockwebserver)
    testImplementation(libs.junit)
}
