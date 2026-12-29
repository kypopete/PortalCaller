import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val version = Properties().apply { file("version.properties").inputStream().use { load(it) } }
val keystorePath: String? = System.getenv("SIGNING_KEYSTORE")

android {
    namespace = "com.kypopete.portalhub"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kypopete.portalhub"
        minSdk = 28 // Portal TV and first-generation Portals run Android 9
        targetSdk = 29
        versionCode = version.getProperty("versionCode").toInt()
        versionName = version.getProperty("versionName")
        buildConfigField(
            "String", "CATALOG_URL",
            "\"https://github.com/kypopete/PortalCaller/releases/latest/download/catalog.json\"",
        )
    }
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
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.11.1")
}
