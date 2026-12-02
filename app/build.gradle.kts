plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.smscore.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.smscore.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 21
        versionName = "1.6"
    }

    // Test signing key comes from the environment (a GitHub Actions secret in CI), never from the repo.
    // Keeping the same key lets each new test APK install over the previous one without losing data.
    val keystorePath: String? = System.getenv("SMSCORE_KEYSTORE")
    signingConfigs {
        if (keystorePath != null) {
            create("test") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SMSCORE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SMSCORE_KEY_ALIAS")
                keyPassword = System.getenv("SMSCORE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (keystorePath != null) signingConfig = signingConfigs.getByName("test")
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("test")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":guard"))
    implementation(project(":backup"))
    implementation(project(":mms"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // In-app updates through the Bazaar app. Talks to Bazaar over IPC only; adds no permissions.
    implementation("com.github.cafebazaar:bazaarUpdater:1.2.0")

    testImplementation("junit:junit:4.13.2")
}
