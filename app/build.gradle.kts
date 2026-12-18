plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// ---------------------------------------------------------------- AdMob IDs
// Two sets. Debug builds ALWAYS use the test set. Release builds use the real set only when
// admobUseRealIds=true in gradle.properties; otherwise they use the test set too.
// Never tap real ads on your own app (or ask testers to): AdMob can suspend the account.

data class AdMobIds(
    val appId: String,
    val banner: String,       // fixed size banner (320x50)
    val listNative: String,   // native ad (320x50) in the transaction list
    val savedNative: String,  // native ad after saving
    val savedBanner: String,  // banner (320x100) after saving, if no native ad
    val rewarded: String
)

// Google's public TEST IDs: test ads only, earns nothing
val testAds = AdMobIds(
    appId = "ca-app-pub-3940256099942544~3347511713",
    banner = "ca-app-pub-3940256099942544/6300978111",
    listNative = "ca-app-pub-3940256099942544/2247696110",
    savedNative = "ca-app-pub-3940256099942544/2247696110",
    savedBanner = "ca-app-pub-3940256099942544/6300978111",
    rewarded = "ca-app-pub-3940256099942544/5224354917"
)

// YOUR IDs from apps.admob.com. The app ID has a ~ in it, the ad unit IDs have a /
val realAds = AdMobIds(
    appId = "ca-app-pub-3561579492896658~5855936569",
    banner = "ca-app-pub-3561579492896658/2719024377",
    listNative = "ca-app-pub-3561579492896658/6247205847",
    savedNative = "ca-app-pub-3561579492896658/6247205847",
    savedBanner = "ca-app-pub-3561579492896658/2719024377",
    rewarded = "ca-app-pub-3561579492896658/4191888146"
)

val useRealAds = providers.gradleProperty("admobUseRealIds").orNull?.trim() == "true"
val releaseAds = if (useRealAds) realAds else testAds

// Stops a half-filled or mixed-up release from being built
if (useRealAds) {
    val units = listOf(realAds.banner, realAds.listNative, realAds.savedNative, realAds.savedBanner, realAds.rewarded)
    require(realAds.appId.startsWith("ca-app-pub-") && "~" in realAds.appId &&
            units.all { it.startsWith("ca-app-pub-") && "/" in it } &&
            (units + realAds.appId).none { "3940256099942544" in it }
    ) { "admobUseRealIds=true, but realAds in app/build.gradle.kts is empty or wrong." }
}

fun com.android.build.api.dsl.VariantDimension.useAds(ids: AdMobIds) {
    manifestPlaceholders["admobAppId"] = ids.appId
    buildConfigField("String", "ADMOB_APP_ID", "\"${ids.appId}\"")
    buildConfigField("String", "ADMOB_BANNER_ID", "\"${ids.banner}\"")
    buildConfigField("String", "ADMOB_LIST_NATIVE_ID", "\"${ids.listNative}\"")
    buildConfigField("String", "ADMOB_SAVED_BANNER_ID", "\"${ids.savedBanner}\"")
    buildConfigField("String", "ADMOB_SAVED_NATIVE_ID", "\"${ids.savedNative}\"")
    buildConfigField("String", "ADMOB_REWARDED_ID", "\"${ids.rewarded}\"")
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
        versionCode = 4
        versionName = "1.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Installs next to the release app, with its own data
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            useAds(testAds)
        }
        release {
            useAds(releaseAds)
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
    // The PaddleOCR models are not in the app: Google Play delivers them when "Better accuracy" is first used
    assetPacks += listOf(":ppocr_pack")
    // Debug builds run from Android Studio are not a Play install, so Play cannot deliver the pack to them.
    // They read the same files straight from the pack folder instead (release builds never include this).
    sourceSets {
        getByName("debug") {
            assets.srcDir("../ppocr_pack/src/main/assets")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true   // lets debug-only code check BuildConfig.DEBUG
    }
}
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// The Next-Gen ads SDK already has these classes; having both breaks the build
configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}

dependencies {
    // Ads: AdMob (Google Mobile Ads Next-Gen SDK) and Google's consent form (UMP)
    implementation("com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk:1.7.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    // Tells the Profile page when a newer version is on Google Play, and starts the update
    implementation("com.google.android.play:app-update:2.1.0")
    implementation("com.google.android.play:review:2.0.2")
    // Downloads the PaddleOCR models (the "ppocr_pack" asset pack) from Google Play
    implementation("com.google.android.play:asset-delivery:2.3.0")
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
    // ONNX Runtime for Android: runs the PaddleOCR models (the "Accurate scanning" setting)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    // Line chart for the stats screen (View-based, shown inside Compose with AndroidView)
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")
}