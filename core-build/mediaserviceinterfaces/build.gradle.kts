// Mirrors MediaServiceCore/mediaserviceinterfaces/build.gradle. The versions are the core's own.
plugins {
    alias(libs.plugins.android.library)
}

apply(from = rootProject.file("SharedModules/constants.gradle"))
fun core(name: String) = extra[name] as String

dependencies {
    implementation(project(":sharedutils"))
    implementation("io.reactivex.rxjava2:rxandroid:${core("rxAndroidVersion")}")
    implementation("io.reactivex.rxjava2:rxjava:${core("rxJavaVersion")}")
    implementation("androidx.annotation:annotation:${core("annotationXVersion")}")
}
