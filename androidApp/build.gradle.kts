import java.io.FileInputStream
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

val keystoreProperties = Properties()
val keystorePropertiesFile = file("key.properties")
if (keystorePropertiesFile.exists()) {
    FileInputStream(keystorePropertiesFile).use { keystoreProperties.load(it) }
}

val envKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val envKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val envKeyAlias = System.getenv("ANDROID_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val envKeyPassword = System.getenv("ANDROID_KEY_ALIAS_PASSWORD")?.takeIf { it.isNotBlank() }

val resolvedStoreFilePath = keystoreProperties.getProperty("storeFile")?.takeIf { it.isNotBlank() } ?: envKeystorePath
val resolvedStorePassword = keystoreProperties.getProperty("storePassword")?.takeIf { it.isNotBlank() } ?: envKeystorePassword
val resolvedKeyAlias = keystoreProperties.getProperty("keyAlias")?.takeIf { it.isNotBlank() } ?: envKeyAlias
val resolvedKeyPassword = keystoreProperties.getProperty("keyPassword")?.takeIf { it.isNotBlank() } ?: envKeyPassword

val hasReleaseSigning = !resolvedStoreFilePath.isNullOrBlank() &&
    !resolvedStorePassword.isNullOrBlank() &&
    !resolvedKeyAlias.isNullOrBlank() &&
    !resolvedKeyPassword.isNullOrBlank() &&
    file(resolvedStoreFilePath).exists()

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

android {
    namespace = "page.kelp"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "page.kelp"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        // Shared Google Play listing `page.kelp`: TV builds always end in `2` (e.g. 70022),
        // Mobile builds always end in `1` (e.g. 70021). Strictly >= 10 for in-place updates over Flutter v6 (code 9).
        val baseVersionCode = providers.gradleProperty("kelpVersionCode").orNull?.toIntOrNull() ?: 7002
        versionCode = baseVersionCode * 10 + 2
        versionName = providers.gradleProperty("kelpVersionName").orNull ?: "7.0.0-beta.3"
    }

    flavorDimensions += "distribution"
    val leanbackOverride = providers.gradleProperty("kelpLeanbackRequired").orNull
    productFlavors {
        create("sideload") {
            dimension = "distribution"
            isDefault = true
            // Keep sideload APKs compatible with uncertified Android boxes unless explicitly overridden.
            manifestPlaceholders["leanbackRequired"] = leanbackOverride ?: "false"
        }
        create("play") {
            dimension = "distribution"
            // Google Play Android TV track requires Leanback without REQUEST_INSTALL_PACKAGES or self-updater.
            manifestPlaceholders["leanbackRequired"] = leanbackOverride ?: "true"
        }
    }

    bundle {
        language {
            // KELP performs UI localization in Kotlin; disabling Play language splits prevents
            // empty/mismatched locale split resource tables from corrupting manifest labels.
            enableSplit = false
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/versions/**"
        }
    }
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(resolvedStoreFilePath!!)
                storePassword = resolvedStorePassword!!
                keyAlias = resolvedKeyAlias!!
                keyPassword = resolvedKeyPassword!!
            }
        }
    }
    val requireReleaseSigning = providers.gradleProperty("kelpRequireReleaseSigning").orNull.equals("true", ignoreCase = true)
    buildTypes {
        release {
            if (requireReleaseSigning && !hasReleaseSigning) {
                throw GradleException("kelpRequireReleaseSigning=true requires Android release keystore (key.properties or ANDROID_KEYSTORE_* env vars).")
            }
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":shared"))
    "sideloadImplementation"(project(":androidUpdater"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.tv.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)

    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.uiToolingPreview)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.client.core)
    debugImplementation(libs.compose.uiTooling)
}
