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
        // Onyx BOOX SDK (fast e-ink pen)
        maven("https://repo.boox.com/repository/maven-public/")
        maven("https://jitpack.io")
    }
}

rootProject.name = "ClipSolve"
include(":app")
