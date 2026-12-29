import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The version is how many commits have changed this app, so any real change becomes an update by itself.
val changes = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD", "--", "src/main", "build.gradle.kts", "../common/src/main", "server.properties", "../server/public/together")
    workingDir = projectDir
}.standardOutput.asText.map { it.trim().toInt() }.get()
val server = Properties().apply { file("server.properties").inputStream().use { load(it) } }
val keystorePath: String? = System.getenv("SIGNING_KEYSTORE")

android {
    namespace = "com.kypopete.portcall"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kypopete.portcall"
        minSdk = 28 // Portal TV and first-generation Portals run Android 9
        targetSdk = 29
        versionCode = changes
        versionName = "0.1.$changes"
        buildConfigField("String", "SERVER", "\"${server.getProperty("url").trim().trimEnd('/')}\"")
        // Portals are ARM. The 32-bit copy is for models with a 32-bit system.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // Games played during calls are shared with the web page, so both sides always match.
    sourceSets["main"].assets.srcDir("../server/public/together")
    buildFeatures { buildConfig = true }

    signingConfigs {
        if (keystorePath != null) create("release") {
            storeFile = file(keystorePath)
            storeType = "PKCS12"
            storePassword = System.getenv("SIGNING_PASSWORD")
            keyAlias = System.getenv("SIGNING_ALIAS")
            keyPassword = System.getenv("SIGNING_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
    testOptions.unitTests.all {
        // Robolectric otherwise fetches its Android runtime from another address; use the same one as Gradle.
        it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        it.systemProperty("robolectric.dependency.repo.id", "central")
    }
    lint {
        // Sideloaded onto Android 9/10 Portals, never published on Google Play.
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi")
    }
}

dependencies {
    implementation(project(":common"))
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.11.1")
}
