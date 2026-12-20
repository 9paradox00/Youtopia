// Mirrors SharedModules/sharedutils/build.gradle. The versions are the core's own.
plugins {
    alias(libs.plugins.android.library)
}

apply(from = rootProject.file("SharedModules/constants.gradle"))
fun core(name: String) = extra[name] as String

android {
    // In debug builds sharedutils logs every HTTP request with its headers and body, the account's tokens
    // included. It looks at nothing but this flag.
    buildTypes.getByName("debug").buildConfigField("boolean", "DEBUG", "false")
}

dependencies {
    implementation(project(":commons-io-2.8.0"))
    implementation("androidx.appcompat:appcompat:${core("appCompatXVersion")}")
    implementation("androidx.preference:preference:${core("preferenceXVersion")}")
    implementation("com.squareup.okhttp3:okhttp:${core("okhttpVersion")}")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:${core("okhttpVersion")}")
    implementation("com.squareup.okhttp3:logging-interceptor:${core("okhttpVersion")}")
    implementation("com.squareup.okhttp3:okhttp-brotli:${core("okhttpBrotliVersion")}")
    implementation("com.localebro:okhttpprofiler:${core("okhttpProfilerVersion")}") {
        exclude(group = "com.squareup.okhttp3", module = "okhttp")
    }
    implementation("org.chromium.net:cronet-api:${core("cronetApiVersion")}")
    implementation("org.chromium.net:cronet-embedded:${core("cronetApiVersion")}")
    implementation("com.google.code.gson:gson:${core("gsonVersion")}")
    implementation("io.reactivex.rxjava2:rxandroid:${core("rxAndroidVersion")}")
    implementation("io.reactivex.rxjava2:rxjava:${core("rxJavaVersion")}")
    implementation("com.jakewharton:disklrucache:${core("diskLruCacheVersion")}")
    implementation("info.guardianproject.netcipher:netcipher:${core("netcipherVersion")}")
    implementation("androidx.core:core-ktx:${core("kotlinCoreXVersion")}")
    implementation("dnsjava:dnsjava:${core("dnsjavaVersion")}")
}
