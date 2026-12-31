pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "SautiDesk"
include(":app", ":core:designsystem", ":core:network")
include(":feature:auth", ":feature:dashboard", ":feature:calls", ":feature:bookings")
include(":feature:customers", ":feature:notifications", ":feature:settings")
