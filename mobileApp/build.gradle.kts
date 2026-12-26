import java.io.FileInputStream
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

val keystoreProperties = Properties()
val mobileKeyProps = file("key.properties")
val sharedAndroidKeyProps = rootProject.file("androidApp/key.properties")
val activeKeyPropsFile = when {
    mobileKeyProps.exists() -> mobileKeyProps
    sharedAndroidKeyProps.exists() -> sharedAndroidKeyProps
    else -> null
}
if (activeKeyPropsFile != null) {
    FileInputStream(activeKeyPropsFile).use { keystoreProperties.load(it) }
}

val envKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val envKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val envKeyAlias = System.getenv("ANDROID_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val envKeyPassword = System.getenv("ANDROID_KEY_ALIAS_PASSWORD")?.takeIf { it.isNotBlank() }

val rawStorePath = keystoreProperties.getProperty("storeFile")?.takeIf { it.isNotBlank() } ?: envKeystorePath
val resolvedStoreFile = rawStorePath?.let { path ->
    val direct = file(path)
    if (direct.exists()) direct else activeKeyPropsFile?.parentFile?.resolve(path)
}
val resolvedStorePassword = keystoreProperties.getProperty("storePassword")?.takeIf { it.isNotBlank() } ?: envKeystorePassword
val resolvedKeyAlias = keystoreProperties.getProperty("keyAlias")?.takeIf { it.isNotBlank() } ?: envKeyAlias
val resolvedKeyPassword = keystoreProperties.getProperty("keyPassword")?.takeIf { it.isNotBlank() } ?: envKeyPassword

val hasReleaseSigning = resolvedStoreFile != null &&
    resolvedStoreFile.exists() &&
    !resolvedStorePassword.isNullOrBlank() &&
    !resolvedKeyAlias.isNullOrBlank() &&
    !resolvedKeyPassword.isNullOrBlank()

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

android {
    namespace = "page.kelp.mobile"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        // Shared Google Play listing `page.kelp` (Phones & Tablets track).
        // Mobile versionCode always ends in `1` (e.g. 70021) so it never collides with Android TV (`70022`).
        applicationId = "page.kelp"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        val baseVersionCode = providers.gradleProperty("kelpVersionCode").orNull?.toIntOrNull() ?: 7002
        versionCode = baseVersionCode * 10 + 1
        versionName = providers.gradleProperty("kelpVersionName").orNull ?: "7.0.0-beta.3"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("sideload") {
            dimension = "distribution"
            isDefault = true
        }
        create("play") {
            dimension = "distribution"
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
                storeFile = resolvedStoreFile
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
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.session)

    // Open-source CameraX + ZXing QR code scanner (zero Google Play Services dependency)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)

    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.uiToolingPreview)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.client.core)
    debugImplementation(libs.compose.uiTooling)
}
