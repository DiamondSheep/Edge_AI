plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.modelforphone.qwen35"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.modelforphone.qwen35"
        minSdk = 27
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        // Keep one stable project signing key so release APKs can upgrade the installed app
        // without clearing its GenieX model cache.
        create("release") {
            storeFile = rootProject.file("keystore/qwen35-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("dev") {
            storeFile = rootProject.file("keystore/qwen35-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("dev")
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            (output as com.android.build.api.variant.impl.VariantOutputImpl)
                .outputFileName.set("edge_ai-${variant.buildType}.apk")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    // Prefer the verified local AAR when present; otherwise resolve GenieX from Maven Central.
    val localGenieX = layout.projectDirectory.file("libs/geniex-android-0.13.0.aar").asFile
    if (localGenieX.isFile && localGenieX.length() == 95_441_574L) {
        implementation(files(localGenieX))
    } else {
        implementation("com.qualcomm.qti:geniex-android:0.13.0")
    }
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
}
