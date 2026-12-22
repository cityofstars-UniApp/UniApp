plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.cityofstars.uniapp"
    compileSdk = 35
    buildToolsVersion = "36.0.0"

    defaultConfig {
        minSdk = 30
        applicationId = "com.cityofstars.uniapp"
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures { compose = true }

    testOptions.unitTests.isIncludeAndroidResources = true
    sourceSets {
        getByName("testDebug").java.srcDir("src/uiTest/java")
        getByName("androidTest").java.srcDir("src/uiTest/java")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":integration-llm"))
    implementation(project(":shared"))
    implementation(project(":feature-sample"))
    implementation(project(":feature-capture"))
    implementation(project(":feature-webview"))
    implementation(project(":core-credentials"))
    implementation(project(":integration-github"))
    implementation(libs.okhttp)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.navigation.compose)
    implementation(libs.activity.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.lifecycle.runtime.compose)

    for (configuration in listOf("testImplementation", "androidTestImplementation")) {
        add(configuration, platform(libs.compose.bom))
        add(configuration, libs.compose.ui.test)
        add(configuration, libs.androidx.junit)
        add(configuration, libs.espresso.core)
    }
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidx.runner)
}
