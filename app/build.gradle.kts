plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "io.github.youtopia"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "io.github.youtopia"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 60
        versionName = "1.8.6"

        // The core brings about 35 MB of native code per ABI. x86_64 is for emulators.
        ndk.abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }

    buildTypes {
        release {
            // R8. What it has to keep is in src/main/keepRules, what to compile ahead of time in baseline-prof.txt.
            optimization { enable = true }
        }
    }

    // The builds the profile module runs are installed next to nothing else, with the debug key.
    androidComponents.finalizeDsl { dsl ->
        dsl.buildTypes.matching { it.name == "nonMinifiedRelease" || it.name == "benchmarkRelease" }.configureEach {
            signingConfig = dsl.signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time on Android 7.
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // The core has Cronet on its classpath but doesn't use it. The library is 5 MB per ABI and isn't
        // aligned for 16 KB memory pages, which newer Android versions warn about.
        jniLibs.excludes += "**/libcronet.*.so"
        // As it would be without Android 7 and 8: newer ones run it right out of the APK.
        dex.useLegacyPackaging = false
    }

    // The tests check that the app can read what this makes.
    sourceSets.getByName("test").java.directories += "../tools/release"

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("liveTests", project.hasProperty("liveTests").toString())
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(project(":mediaserviceinterfaces"))
    implementation(project(":youtubeapi"))
    implementation(project(":sharedutils"))
    implementation(libs.rxjava)
    // The core's, for the requests it doesn't make. It's in the app anyway, with the core.
    apply(from = rootProject.file("SharedModules/constants.gradle"))
    compileOnly("com.squareup.okhttp3:okhttp:${project.extra["okhttpVersion"]}")
    compileOnly("com.squareup.retrofit2:retrofit:${project.extra["retrofitVersion"]}")

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.browser)
    // Hands the profile in the APK to Android on the first start, as Google Play would at installation.
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.transformer)
    implementation(libs.media3.ui.compose)

    // Coil's own network modules need OkHttp 4 or Ktor, see UrlConnectionNetworkClient.
    implementation(libs.coil.compose)
    implementation(libs.coil.network.core)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.glass)
    // Reads QR codes. Only from bitmaps: what it has for the camera isn't needed.
    implementation(libs.zxing) { exclude(group = "androidx.camera") }

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.rx2)
    implementation(libs.kotlinx.serialization.json)
    // Media3 speaks ListenableFuture.
    implementation(libs.kotlinx.coroutines.guava)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.media3.test.utils)
    testImplementation(libs.media3.test.utils.robolectric)
}
