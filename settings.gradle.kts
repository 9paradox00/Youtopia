pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Youtopia"
include(":app")
include(":baselineprofile")

// The modules of the core that the app needs. Their sources are in the submodules and stay unmodified; their build
// scripts are ours, in core-build/: the core's own ones are written for AGP 4 and its kotlin-android plugin, which
// AGP 9 no longer takes. See core-build/README.md.
val coreModules = mapOf(
    "mediaserviceinterfaces" to "MediaServiceCore/mediaserviceinterfaces",
    "youtubeapi" to "MediaServiceCore/youtubeapi",
    "sharedutils" to "SharedModules/sharedutils",
    "commons-io-2.8.0" to "SharedModules/commons-io-2.8.0",
    "j2v8" to "SharedModules/j2v8",
)
for (name in coreModules.keys) {
    include(":$name")
    project(":$name").projectDir = file("core-build/$name")
}
(gradle as ExtensionAware).extra["coreModules"] = coreModules
