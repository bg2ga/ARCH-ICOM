// ARCH ICOM高级版 — Icom direct-control application for IC-705, IC-7300MK2 and IC-9700.
pluginManagement {
    repositories {
        google()                                     // Android Gradle plugin, AndroidX
        mavenCentral()                               // Kotlin, libraries
        gradlePluginPortal()                         // other plugins
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS) // all repositories declared here
    repositories {
        google()                                     // AndroidX
        mavenCentral()                               // kotlinx
        maven("https://jitpack.io")                  // usb-serial-for-android (IC-705 CI-V)
    }
}
rootProject.name = "ARCHICOMADVANCED"                      // project name
include(":app")                                      // the app module
