// Mirrors MediaServiceCore/youtubeapi/build.gradle, as its ststable flavor. The versions are the core's own.
plugins {
    alias(libs.plugins.android.library)
}

apply(from = rootProject.file("SharedModules/constants.gradle"))
fun core(name: String) = extra[name] as String

dependencies {
    implementation(project(":commons-io-2.8.0"))
    implementation(project(":sharedutils"))
    implementation(project(":mediaserviceinterfaces"))
    implementation(project(":j2v8"))
    implementation("com.squareup.retrofit2:retrofit:${core("retrofitVersion")}")
    implementation("com.squareup.retrofit2:converter-gson:${core("retrofitVersion")}")
    implementation("com.google.code.gson:gson:${core("gsonVersion")}")
    implementation("com.jayway.jsonpath:json-path:${core("jsonPathVersion")}")
    implementation("com.google.net.cronet:cronet-okhttp:${core("cronetOkHttpVersion")}")
    implementation("org.chromium.net:cronet-api:${core("cronetApiVersion")}")
    implementation("io.reactivex.rxjava2:rxandroid:${core("rxAndroidVersion")}")
    implementation("io.reactivex.rxjava2:rxjava:${core("rxJavaVersion")}")
    implementation("androidx.annotation:annotation:${core("annotationXVersion")}")
    implementation("androidx.core:core-ktx:${core("kotlinCoreXVersion")}")
    // The core asks for coroutines with the Kotlin version number, there's no such release.
    implementation(libs.kotlinx.coroutines.android)
    implementation("com.github.florianingerl.util:regex:${core("florianingerlRegexVersion")}")
    implementation("androidx.webkit:webkit:${core("webkitVersion")}")
    implementation("com.grack:nanojson:${core("nanojsonVersion")}")
}
