// Records app/src/main/baseline-prof.txt, the list of code Android compiles ahead of
// time at install. On an emulator (API 33 or newer, or a rootable one), as the first
// build after the start-up path changes:
//   gradlew :app:assembleFdroidProfile :baselineprofile:assembleFdroidProfile
//   install both, then
//   adb -s <emulator> shell am instrument -w -e class com.sysadmindoc.alarmclock.baselineprofile.RecordBaselineProfile com.sysadmindoc.alarmclock.baselineprofile/androidx.test.runner.AndroidJUnitRunner
//   and pull the *-baseline-prof.txt it names over app/src/main/baseline-prof.txt
// MeasureStartup compares a cold start with and without it. Build and install both
// again first, and on an emulator add -e androidx.benchmark.suppressErrors EMULATOR.
plugins {
    id("com.android.test")
}

android {
    namespace = "com.sysadmindoc.alarmclock.baselineprofile"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // An emulator's timings are only compared with each other.
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }

    buildTypes {
        create("profile") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("play") { dimension = "distribution" }
        create("fdroid") { dimension = "distribution" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    targetProjectPath = ":app"
    // The test runs in its own process, so it can kill and restart the app.
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test:runner:1.7.0")
    implementation("androidx.test.uiautomator:uiautomator:2.4.1")
}

androidComponents {
    // Only the profile build type has an app to point at.
    beforeVariants { variant -> variant.enable = variant.buildType == "profile" }
}
