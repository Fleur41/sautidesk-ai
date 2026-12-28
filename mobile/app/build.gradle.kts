plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val debugApiUrl = providers.gradleProperty("sautidesk.debugApiUrl").get()
val releaseApiUrl = providers.gradleProperty("sautidesk.releaseApiUrl").getOrElse("")

android {
    namespace = "com.sautidesk.app"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.sautidesk.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }
    buildTypes {
        debug { buildConfigField("String", "API_URL", "\"$debugApiUrl\"") }
        release {
            buildConfigField("String", "API_URL", "\"$releaseApiUrl\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val checkReleaseUrl = tasks.register("checkReleaseUrl") {
    val url = releaseApiUrl
    doLast {
        check(url.startsWith("https://")) { "Set sautidesk.releaseApiUrl to the deployed https:// address." }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkReleaseUrl) }

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:network"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:dashboard"))
    implementation(project(":feature:calls"))
    implementation(project(":feature:bookings"))
    implementation(project(":feature:settings"))
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
}
