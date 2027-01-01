import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.cambraia.openherdr"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // Differs from the namespace so this fork installs next to upstream, which has another signing key.
        applicationId = "io.github.marclaw.openherdr"
        minSdk = 29
        targetSdk = 36
        versionCode = 5
        versionName = "0.5.0"
        // sherpa-onnx's native libraries are most of the APK, so it holds only those for phones.
        // -PwithX86 adds the ones for Intel devices, which most emulators are.
        ndk {
            abiFilters += "arm64-v8a"
            if (providers.gradleProperty("withX86").isPresent) abiFilters += "x86_64"
        }
    }

    // Release signing comes from a properties file kept outside the repository
    // (OPENHERDR_KEYSTORE_PROPERTIES, default ~/.config/openherdr-release/keystore.properties).
    // Without it, release builds fall back to the debug key so anyone can build and install.
    val keystoreFile = file(
        System.getenv("OPENHERDR_KEYSTORE_PROPERTIES")
            ?: "${System.getProperty("user.home")}/.config/openherdr-release/keystore.properties",
    )
    val releaseSigning = keystoreFile.takeIf { it.isFile }?.let { f ->
        val props = Properties().apply { f.inputStream().use(::load) }
        signingConfigs.create("release") {
            storeFile = file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = releaseSigning ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.all {
            // Integration tests read OPENHERDR_IT_* from the environment; see AGENTS.md.
            it.environment(System.getenv().filterKeys { key -> key.startsWith("OPENHERDR_IT") })
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.jsch)
    implementation(libs.bcprov)
    implementation(libs.profileinstaller)
    implementation(libs.backdrop)
    implementation(libs.kyant.shapes)
    implementation(libs.markdown.m3)
    // Speech recognition runtime; fetch with scripts/fetch-sherpa.sh (not committed, ~50 MB).
    implementation(files("libs/sherpa-onnx-1.13.8.aar"))
    // Unpacks the speech model, a .tar.bz2; Android has no bzip2 of its own.
    implementation(libs.commons.compress)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
