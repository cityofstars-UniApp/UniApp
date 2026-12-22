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
include(":core-credentials", ":integration-github", ":integration-llm")
include(":feature-webview")
project(":composeApp").projectDir = file("android/composeApp")
project(":shared").projectDir = file("android/shared")
project(":feature-sample").projectDir = file("android/feature-sample")
project(":feature-capture").projectDir = file("android/feature-capture")
project(":core-credentials").projectDir = file("android/core-credentials")
project(":integration-github").projectDir = file("android/integration-github")
project(":feature-webview").projectDir = file("android/feature-webview")
project(":integration-llm").projectDir = file("android/integration-llm")
