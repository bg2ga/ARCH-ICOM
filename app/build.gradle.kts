import java.util.Properties                          // keystore.properties reader

// ARCH-ICOM for Hytera uses Kotlin and Jetpack Compose.
plugins {
    alias(libs.plugins.android.application)          // Android app
    alias(libs.plugins.kotlin.compose)               // Compose compiler
}

// The build server supplies release signing credentials through the environment.
val signing = Properties().apply {
    val store = System.getenv("IC705_KEYSTORE")
    if (!store.isNullOrBlank()) {
        setProperty("storeFile", store)
        setProperty("storePassword", System.getenv("IC705_KEYSTORE_PASSWORD") ?: "")
        setProperty("keyAlias", System.getenv("IC705_KEY_ALIAS") ?: "")
        setProperty("keyPassword", System.getenv("IC705_KEY_PASSWORD") ?: "")
    }
}

val buildingRelease = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
if (buildingRelease && signing.getProperty("storeFile") == null) {
    throw GradleException("ARCH ICOM高级版 release signing is required: set IC705_KEYSTORE, IC705_KEYSTORE_PASSWORD, IC705_KEY_ALIAS and IC705_KEY_PASSWORD")
}

// Every variant packages the userspace Tailscale node and its license notices.
val tailnetSource = layout.projectDirectory.dir("src/main/go/tailnet")
val tailnetOutput = layout.buildDirectory.dir("generated/tailnet")
val buildTailnet = tasks.register<Exec>("buildTailnet") {
    inputs.dir(tailnetSource)
    outputs.dir(tailnetOutput)
    val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
    commandLine(providers.environmentVariable("PYTHON").getOrElse(python),
        tailnetSource.file("build.py").asFile, tailnetOutput.get().asFile)
}
tasks.named("preBuild").configure { dependsOn(buildTailnet) }

android {
    namespace = "uk.hamdigital"                      // Kotlin package / R class
    compileSdk = 37                                  // Android 17 APIs (the current Compose libraries need them)

    sourceSets.getByName("main") {
        jniLibs.directories.add(tailnetOutput.get().dir("jniLibs").asFile.absolutePath)
        assets.directories.add(tailnetOutput.get().dir("assets").asFile.absolutePath)
    }

    defaultConfig {
        applicationId = "cn.arch.icom.hytera"              // retained so ARCH-705 2.5.0 users can upgrade in place
        minSdk = 25                                  // PDC760 runs Android 7.1.2 (API 25)
        targetSdk = 35                               // Android 15 behaviour
        versionCode = 27
        versionName = "1.0.26-HYTERA"
    }

    signingConfigs {
        if (signing.getProperty("storeFile") != null) create("release") { // the release key
            storeFile = file(signing.getProperty("storeFile"))     // keystore
            storePassword = signing.getProperty("storePassword")  // its password
            keyAlias = signing.getProperty("keyAlias")            // the key in it
            keyPassword = signing.getProperty("keyPassword")      // the key's password
        }
    }

    buildTypes {
        debug {
            // Debug builds use the Android debug key, never the release key.
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it } // signed with the release key when it is set up
            isMinifyEnabled = true
            isShrinkResources = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17 // Java 17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true } // Jetpack Compose; BuildConfig (VERSION_NAME for the startup screen and Guide)
}

dependencies {
    implementation(libs.androidx.core.ktx)                     // Kotlin helpers for Android
    implementation(libs.androidx.lifecycle.runtime.ktx)        // lifecycle scopes
    implementation(libs.androidx.lifecycle.viewmodel.compose)  // viewModel() in Compose
    implementation(libs.androidx.lifecycle.runtime.compose)    // collectAsStateWithLifecycle
    implementation(libs.androidx.activity.compose)             // setContent
    implementation(platform(libs.androidx.compose.bom))        // Compose versions
    implementation(libs.androidx.ui)                           // Compose UI
    implementation(libs.androidx.ui.graphics)                  // drawing
    implementation(libs.androidx.ui.tooling.preview)           // previews
    implementation(libs.androidx.material3)                    // Material 3
    implementation(libs.androidx.material.icons.extended)      // icons
    implementation(libs.androidx.datastore.preferences)        // settings
    implementation(libs.kotlinx.coroutines.android)            // coroutines
    implementation(libs.usb.serial)                            // USB serial (CDC-ACM) for the IC-705 CI-V port (MIT)
    debugImplementation(libs.androidx.ui.tooling)              // layout inspector
    testImplementation("junit:junit:4.13.2")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}



