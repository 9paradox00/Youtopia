import com.android.build.api.dsl.LibraryExtension
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
}

// ---------------------------------------------------------------------------------------------
// The core's modules: our build scripts in core-build/, its unmodified sources in the submodules.
// ---------------------------------------------------------------------------------------------
@Suppress("UNCHECKED_CAST")
val coreModules = (gradle as ExtensionAware).extra["coreModules"] as Map<String, String>

subprojects {
    val sources = coreModules[name]?.let { rootProject.file("$it/src/main") } ?: return@subprojects

    plugins.withId("com.android.library") {
        extensions.configure<LibraryExtension> {
            // The core's manifests still name the package, which AGP no longer reads.
            val manifestFile = File(sources, "AndroidManifest.xml")
            namespace = Regex("package=\"([^\"]+)\"").find(manifestFile.readText())?.groupValues?.get(1)
                ?: error("No package in $manifestFile")
            compileSdk = libs.versions.compileSdk.get().toInt()
            defaultConfig.minSdk = libs.versions.minSdk.get().toInt()
            buildFeatures.buildConfig = true
            // As the core's own build scripts have it.
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_1_8
                targetCompatibility = JavaVersion.VERSION_1_8
            }

            sourceSets.named("main") {
                manifest.srcFile(manifestFile)
                // The core keeps its Kotlin among the Java sources.
                File(sources, "java").takeIf { it.isDirectory }?.let {
                    java.directories += it.path
                    kotlin.directories += it.path
                }
                File(sources, "res").takeIf { it.isDirectory }?.let { res.directories += it.path }
                File(sources, "assets").takeIf { it.isDirectory }?.let { assets.directories += it.path }
                File(sources, "jniLibs").takeIf { it.isDirectory }?.let { jniLibs.directories += it.path }
                File(sources, "resources").takeIf { it.isDirectory }?.let { resources.directories += it.path }
            }
        }
    }
}

allprojects {
    configurations.configureEach {
        resolutionStrategy {
            // The core's Kotlin sources use the OkHttp 3 accessors, which are compile errors in OkHttp 4.
            force("com.squareup.okhttp3:okhttp:3.12.13")
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The scripts in core-build/ copy the core's lists of modules and dependencies. When an update of
// the submodules changes those, the build stops until the copies are checked.
// ---------------------------------------------------------------------------------------------
val mirroredCoreScripts = listOf(
    "MediaServiceCore/core_settings.gradle",
    "SharedModules/core_settings.gradle",
) + coreModules.values.map { "$it/build.gradle" }
val coreChecksums = file("core-build/mirrored.sha256")

fun currentCoreChecksums(): String = mirroredCoreScripts.joinToString("") { path ->
    val digest = MessageDigest.getInstance("SHA-256").digest(file(path).readBytes())
    digest.joinToString("") { "%02x".format(it) } + "  $path\n"
}

val checkCoreScripts = tasks.register("checkCoreScripts") {
    description = "Fails if the core's build scripts have changed since core-build/ was last checked against them."
    val expected = coreChecksums
    inputs.files(mirroredCoreScripts, expected)
    doLast {
        val changed = currentCoreChecksums().lines().toSet() - expected.readText().lines().toSet()
        if (changed.isNotEmpty()) {
            throw GradleException(
                "The core's build scripts have changed:\n" +
                    changed.joinToString("\n") { "  " + it.substringAfter("  ") } +
                    "\nBring the same changes to core-build/ (see core-build/README.md), " +
                    "then run ./gradlew acceptCoreScripts.",
            )
        }
    }
}

tasks.register("acceptCoreScripts") {
    description = "Records the core's build scripts as checked against core-build/."
    doLast { coreChecksums.writeText(currentCoreChecksums()) }
}

subprojects {
    tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkCoreScripts) }
}
