plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.manu.txnkeeper"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.manu.txnkeeper"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Installs next to the release app, with its own data
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            optimization {
                enable = true
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true   // lets debug-only code check BuildConfig.DEBUG
    }
}
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
//    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.junit.jupiter)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Names the main object in a photo (notebook, bottle ...) when the receipt text gives no title
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.github.manveer13667594:ManuDesignSystem:v1.0.7")
    // Plays the speaking animation (res/raw/voice_speaking.riv) on the voice screen
    implementation("app.rive:rive-android:10.4.5")
    implementation("androidx.startup:startup-runtime:1.2.0")
    // Plays the swipe hand animation (res/raw/swipe_left.json) in the first-launch hint
    implementation("com.airbnb.android:lottie-compose:6.6.2")
    // implementation("com.github.manveer13667594:oneui-design:v1.0.1")
    val camerax = "1.6.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation(project(":whisperkit"))
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    // Line chart for the stats screen (View-based, shown inside Compose with AndroidView)
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")
}
