import java.time.LocalDate

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val gitCommitCount = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "1" } }.orElse("1")

val gitShortSha = providers.exec {
    commandLine("git", "rev-parse", "--short", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "dev" } }.orElse("dev")

android {
    namespace = "no.synth.homeywidget"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "no.synth.homeywidget"
        minSdk = 33
        targetSdk = 37

        val commitCount = gitCommitCount.get()
        versionCode = commitCount.toIntOrNull() ?: 1
        versionName = "$commitCount.${gitShortSha.get()} ${LocalDate.now()}"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            test.testLogging { events("passed", "failed", "skipped") }
        }
    }
}

// Installs and launches on one device: ANDROID_SERIAL, else the first USB device, else any device.
tasks.register("runDebug") {
    group = "install"
    dependsOn("assembleDebug")
    val adbPath = androidComponents.sdkComponents.adb.map { it.asFile.path }
    val apk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
    val serialEnv = providers.environmentVariable("ANDROID_SERIAL")
    doLast {
        fun adb(vararg args: String) = ProcessBuilder(adbPath.get(), *args).redirectErrorStream(true).start()
            .run { inputStream.bufferedReader().readText().also { check(waitFor() == 0) { it } } }
        val devices = adb("devices", "-l").lines().filter { " device " in it }
        val serial = serialEnv.orNull
            ?: (devices.find { "usb:" in it } ?: devices.firstOrNull() ?: error("No device")).substringBefore(" ")
        adb("-s", serial, "install", "-r", "-d", apk.get().asFile.path)
        adb("-s", serial, "shell", "am", "start", "-n", "no.synth.homeywidget.debug/no.synth.homeywidget.MainActivity")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.timber)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
}
