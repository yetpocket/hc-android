plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.herdr.android"
    compileSdk = libs.versions.compileSdk.get().toInt()
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        applicationId = "dev.herdr.android"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = providers.gradleProperty("hcVersionCode").orNull?.toIntOrNull() ?: 1
        versionName = providers.gradleProperty("hcVersionName").orNull?.takeIf { it.isNotBlank() } ?: "0.1.5"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        val ksPath = providers.gradleProperty("hcKeystorePath").orNull
            ?: System.getenv("HC_ANDROID_KEYSTORE_PATH")
        if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = providers.gradleProperty("hcKeystorePassword").orNull
                    ?: System.getenv("HC_ANDROID_KEYSTORE_PASSWORD")
                    ?: ""
                keyAlias = providers.gradleProperty("hcKeyAlias").orNull
                    ?: System.getenv("HC_ANDROID_KEY_ALIAS")
                    ?: ""
                keyPassword = providers.gradleProperty("hcKeyPassword").orNull
                    ?: System.getenv("HC_ANDROID_KEY_PASSWORD")
                    ?: ""
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val skipGradleSign = providers.gradleProperty("hcSkipGradleSign").orNull.equals("true", ignoreCase = true)
            signingConfig = if (skipGradleSign) {
                null
            } else {
                signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            }
            vcsInfo {
                include = false
            }
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                val m2Dir = file("${System.getProperty("user.home")}/.m2/repository/org/robolectric/android-all-instrumented/15-robolectric-13954326-i7")
                if (m2Dir.exists()) {
                    it.systemProperty("robolectric.offline", "true")
                    it.systemProperty("robolectric.dependency.dir", m2Dir.absolutePath)
                }
                System.getProperty("hc.verify.apk")?.let { apkPath ->
                    it.systemProperty("hc.verify.apk", apkPath)
                }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.version",
                "META-INF/androidx/**",
                "META-INF/com/android/build/gradle/**",
                "DebugProbesKt.bin",
            )
        }
    }
}

dependencies {
    implementation(project(":core:herdr"))
    implementation(project(":core:terminal"))
    implementation(project(":core:transport"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.preview)
    debugImplementation(libs.compose.tooling)

    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.zxing)

    testImplementation(libs.junit)
    testImplementation(libs.tink.android)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.compose.ui.test.manifest)
}
