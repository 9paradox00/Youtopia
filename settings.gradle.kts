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

rootProject.name = "SmartTubeMobile"
include(":app")

// The core ships its own module list. It expects SharedModules to be a sibling of MediaServiceCore.
(gradle as ExtensionAware).extra["mediaServiceCoreRoot"] = file("MediaServiceCore")
apply(from = "MediaServiceCore/core_settings.gradle")
