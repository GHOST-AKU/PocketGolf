import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
// Keep account-bound partner dependencies and permissions out of portable APKs.
val stepPartner=providers.gradleProperty("stepPartner").getOrElse("portable")
require(stepPartner in setOf("portable","huawei","xiaomi"))
android {
    sourceSets.getByName("main").java.srcDir("src/$stepPartner/kotlin")
    if(stepPartner!="portable") {
        val id=providers.gradleProperty("stepPartnerAppId").get()
        require(id.isNotBlank()) { "An approved partner App ID is required" }
        defaultConfig.manifestPlaceholders["stepPartnerAppId"]=id
        listOf("debug","release").forEach {
            sourceSets.getByName(it).manifest.srcFile("src/$stepPartner/AndroidManifest.xml")
        }
    }
    namespace = "com.ghostaku.pocketgolf"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.ghostaku.pocketgolf"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "0.10.6"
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
    if(stepPartner=="xiaomi") implementation(files(providers.gradleProperty("miHealthAar").get()))
    if(stepPartner=="huawei") implementation("com.huawei.hms:health:6.11.0.300")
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

// Xiaomi supplies the partner SDK as an AAR. Resolve the public types from
// that exact artifact at build time, with no runtime reflection or vendor stubs.
if(stepPartner=="xiaomi") {
    val sdk=file(providers.gradleProperty("miHealthAar").get())
    val generated=layout.buildDirectory.dir("generated/xiaomi")
    val imports=tasks.register("bindXiaomiHealth") {
        inputs.file(sdk)
        outputs.dir(generated)
        doLast {
            val types=setOf("MiHealthKit","MiAuthResult","SettingController","DataType","Field")
            val found=mutableMapOf<String,String>()
            ZipFile(sdk).use { aar ->
                ZipInputStream(aar.getInputStream(aar.getEntry("classes.jar"))).use { jar ->
                    while(true) {
                        val entry=jar.nextEntry ?: break
                        val type=entry.name.substringAfterLast('/').removeSuffix(".class")
                        if(type !in types) continue
                        require(type !in found) { "Ambiguous Xiaomi SDK type: $type" }
                        found[type]=entry.name.removeSuffix(".class").replace('/','.')
                    }
                }
            }
            require(found.keys==types) { "Missing Xiaomi SDK types: ${types-found.keys}" }
            val target=generated.get().file("MiTypes.kt").asFile
            target.parentFile.mkdirs()
            target.writeText("package com.ghostaku.pocketgolf\n"+
                types.joinToString("\n") { "internal typealias $it = ${found.getValue(it)}" })
        }
    }
    android.sourceSets.getByName("main").java.srcDir(generated)
    tasks.named("preBuild") { dependsOn(imports) }
}
