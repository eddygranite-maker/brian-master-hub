import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.aibutlerbrian"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.aibutlerbrian"
        minSdk = 29
        targetSdk = 37
        versionCode = 20
        versionName = "2.11-preview"

        val localProps = Properties().apply {
            val file = rootProject.file("local.properties")
            if (file.isFile) {
                file.inputStream().use { load(it) }
            }
        }
        fun readConfigProp(name: String, default: String = ""): String = (
            localProps.getProperty(name)?.takeIf { it.isNotBlank() }
                ?: providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }
                ?: System.getenv(name)?.takeIf { it.isNotBlank() }
                ?: default
            ).trim()

        val geminiLiveApiKey = readConfigProp("GEMINI_LIVE_API_KEY")
            .ifBlank { readConfigProp("GEMINI_API_KEY") }
        val geminiApiKey = readConfigProp("GEMINI_API_KEY")
            .ifBlank { geminiLiveApiKey }
        val geminiLiveModel = readConfigProp(
            "GEMINI_LIVE_MODEL",
            "models/gemini-2.5-flash-native-audio-preview",
        )
        val tuyaAccessId = readConfigProp("TUYA_ACCESS_ID")
        val tuyaAccessSecret = readConfigProp("TUYA_ACCESS_SECRET")
        val tuyaUserUid = readConfigProp("TUYA_USER_UID")
        val leproPackageName = readConfigProp("LEPRO_PACKAGE_NAME", "com.lepro.home")

        buildConfigField("String", "GEMINI_API_KEY", "\"" + geminiApiKey.escapeForBuildConfig() + "\"")
        buildConfigField("String", "GEMINI_LIVE_API_KEY", "\"" + geminiLiveApiKey.escapeForBuildConfig() + "\"")
        buildConfigField("String", "GEMINI_LIVE_MODEL", "\"" + geminiLiveModel.escapeForBuildConfig() + "\"")
        buildConfigField("String", "TUYA_ACCESS_ID", "\"" + tuyaAccessId.escapeForBuildConfig() + "\"")
        buildConfigField("String", "TUYA_ACCESS_SECRET", "\"" + tuyaAccessSecret.escapeForBuildConfig() + "\"")
        buildConfigField("String", "TUYA_USER_UID", "\"" + tuyaUserUid.escapeForBuildConfig() + "\"")
        buildConfigField("String", "LEPRO_PACKAGE_NAME", "\"" + leproPackageName.escapeForBuildConfig() + "\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    flavorDimensions += "edition"
    productFlavors {
        create("v1") {
            dimension = "edition"
            buildConfigField("Boolean", "IS_V2_EDITION", "false")
        }
        create("v2") {
            dimension = "edition"
            applicationIdSuffix = ".v2"
            versionNameSuffix = "-v2"
            buildConfigField("Boolean", "IS_V2_EDITION", "true")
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
}

fun String.escapeForBuildConfig(): String = replace("\\", "\\\\").replace("\"", "\\\"")

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("com.google.android.gms:play-services-cast-framework:22.3.1")
    implementation("com.k2fsa:sherpa-onnx:1.13.8@aar")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
