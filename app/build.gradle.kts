import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Cle de signature hors du depot : ~/.signing/minitransport/signing.properties
val signing: Properties? = File(System.getProperty("user.home"), ".signing/minitransport/signing.properties")
    .takeIf { it.isFile }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

tasks.matching { it.name == "assembleRelease" || it.name == "packageRelease" }.configureEach {
    doFirst { if (signing == null) throw GradleException("Cle de signature introuvable : ~/.signing/minitransport/signing.properties") }
}

android {
    namespace = "com.demalet.minitransport"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.demalet.minitransport"
        minSdk = 31
        targetSdk = 35
        versionCode = (property("mini.versionCode") as String).toInt().coerceAtLeast(1)
        versionName = property("mini.versionName") as String
        // Le S25 Ultra et l'emulateur de travail : pas de moteur 3D pour les vieux processeurs.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (signing != null) create("mini") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("mini")
        }
        debug { signingConfigs.findByName("mini")?.let { signingConfig = it } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.all { it.testLogging { showStandardStreams = true }
        // Suite complete : cinq processus. Un essai demande par son nom reste seul.
        if (project.hasProperty("parts")) { it.systemProperty("parts", "1"); it.maxParallelForks = 5 } } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.android.filament:filament-android:1.70.0")
    androidTestImplementation("com.google.android.filament:filamat-android:1.70.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
