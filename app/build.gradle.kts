import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing reads keystore.properties, which is gitignored and never
// committed: storeFile, storePassword, keyAlias, keyPassword. Without it a
// release build still assembles, unsigned, so the build itself can be checked.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.example.nflsimtext"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // What Google Play knows the app by, and permanent once published. It
        // is not the code's package: the namespace above stays as it was,
        // because Play reads only this and renaming every source file would
        // buy nothing.
        applicationId = "io.github.itstrue54.gridirondynasty"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "1.8"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystoreProperties.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // A development build installs beside the store one, not over it.
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.core)
    // Google Play's in-app review: the native rating sheet, shown by the Play Store app.
    implementation(libs.play.review.ktx)
    // review-ktx (and Play services under it) asks for fragment 1.1.0, which Play
    // Console flags as outdated; the app uses no fragments itself, this only lifts it.
    implementation(libs.androidx.fragment)

    // The whole simulation. :data brings :engine with it.
    implementation(project(":data"))
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}