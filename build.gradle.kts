import com.android.build.gradle.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// ---------------------------------------------------------------------------------------------
// Adapters for the MediaServiceCore / SharedModules submodules. They are written for AGP 7 and
// Kotlin 1.8 and must stay unmodified, so everything a newer toolchain needs is supplied here.
// ---------------------------------------------------------------------------------------------
val coroutinesVersion = libs.versions.coroutines.get()

subprojects {
    // Every library module in this build comes from the submodules.
    plugins.withId("com.android.library") {
        extensions.configure<LibraryExtension> {
            // AGP 8 no longer takes the namespace from the manifest's package attribute.
            val manifest = file("src/main/AndroidManifest.xml").readText()
            namespace = Regex("package=\"([^\"]+)\"").find(manifest)?.groupValues?.get(1)
                ?: error("No package in the manifest of $path")
            buildFeatures.buildConfig = true

            // In debug builds sharedutils logs every HTTP request with its headers and body,
            // the account's tokens included. It looks at nothing but this flag.
            if (name == "sharedutils") {
                buildTypes.getByName("debug").buildConfigField("boolean", "DEBUG", "false")
            }
        }

        // These modules compile their Java for 1.8; Kotlin would otherwise target the JDK in use.
        tasks.withType<KotlinCompile>().configureEach {
            compilerOptions.jvmTarget.set(JvmTarget.JVM_1_8)
        }
    }

    configurations.configureEach {
        resolutionStrategy {
            // The core's Kotlin sources use the OkHttp 3 accessors, which are compile errors in OkHttp 4.
            force("com.squareup.okhttp3:okhttp:3.12.13")

            eachDependency {
                // youtubeapi asks for coroutines with the Kotlin version number: there's no such release.
                if (requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-coroutines")) {
                    useVersion(coroutinesVersion)
                }
            }
        }
    }
}
