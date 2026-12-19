pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "UniApp"
include(":composeApp", ":shared", ":feature-sample", ":feature-capture")
project(":composeApp").projectDir = file("android/composeApp")
project(":shared").projectDir = file("android/shared")
project(":feature-sample").projectDir = file("android/feature-sample")
project(":feature-capture").projectDir = file("android/feature-capture")
