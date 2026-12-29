plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
android {
    namespace = "com.ghostaku.pocketgolf"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.ghostaku.pocketgolf"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "0.10.3"
        resourceConfigurations += listOf("zh","en")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    implementation(project(":core"))
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.room:room-runtime:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
tasks.withType<Test>().configureEach {
    maxHeapSize = "1700m"
    // Keep each native Robolectric display and Compose frame clock isolated.
    forkEvery = 1
    // Keep coroutines and Compose on the same simulated Android clock.
    systemProperty("kotlinx.coroutines.main.delay","true")
    System.getProperty("robolectric.dependency.dir")?.let { systemProperty("robolectric.dependency.dir", it) }
}
