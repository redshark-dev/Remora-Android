plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "io.github.redshark_dev.remora"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.redshark_dev.remora"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    lint {
        warningsAsErrors = true
        disable += listOf("AndroidGradlePluginVersion", "DataExtractionRules", "GradleDependency", "NewerVersionAvailable")
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.coil)
    implementation(libs.coil.network)
    implementation(libs.compose.foundation)
    implementation(libs.media3.dash)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.inspector)
    implementation(libs.media3.muxer)
    implementation(libs.media3.session)
    implementation(libs.profileinstaller)
    implementation(libs.room.runtime)
    implementation(libs.serialization.json)
    implementation(project(":youtube"))
    ksp(libs.room.compiler)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.coroutines.test)
    testImplementation(libs.sqlite.bundled)
    testImplementation(libs.zxing)
    baselineProfile(project(":benchmark"))
}
