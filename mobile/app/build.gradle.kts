import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// From your Firebase project, see README.md. Without this file the app has no push notifications.
if (file("google-services.json").exists()) apply(plugin = libs.plugins.google.services.get().pluginId)

val debugApiUrl = providers.gradleProperty("sautidesk.debugApiUrl").get()
val releaseApiUrl = providers.gradleProperty("sautidesk.releaseApiUrl").getOrElse("")

// Your signing key, see README.md. Without this file the release build is unsigned.
val signing = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("keystore.properties")).asText.orNull
        ?.let { load(it.reader()) }
}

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
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            fun value(name: String) = checkNotNull(signing.getProperty(name)) { "keystore.properties has no $name." }
            storeFile = rootProject.file(value("storeFile"))
            storePassword = value("storePassword")
            keyAlias = value("keyAlias")
            keyPassword = value("keyPassword")
        }
    }
    buildTypes {
        debug { buildConfigField("String", "API_URL", "\"$debugApiUrl\"") }
        release {
            buildConfigField("String", "API_URL", "\"$releaseApiUrl\"")
            signingConfig = signingConfigs.findByName("release")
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
    implementation(project(":feature:customers"))
    implementation(project(":feature:notifications"))
    implementation(project(":feature:settings"))
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.firebase.messaging)
}
