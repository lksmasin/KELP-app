import org.jetbrains.compose.desktop.application.dsl.TargetFormat
plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

dependencies {
    implementation(project(":shared"))

    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.ktor.client.core)
    implementation(libs.kotlinx.coroutinesSwing)
    implementation(libs.jna)
    implementation(libs.jna.platform)

    implementation(libs.compose.uiToolingPreview)

    testImplementation(libs.kotlin.testJunit)
}

compose.desktop {
    application {
        mainClass = "page.kelp.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.AppImage)
            packageName = "page.kelp"
            packageVersion = "2.0.0"
            description = "KELP - Neutral Open-Source Media Center"
            vendor = "KELP"
            copyright = "© 2026 KELP"
            linux {
                iconFile.set(project.file("src/main/resources/icons/kelp_icon.png"))
                menuGroup = "AudioVideo"
            }
            windows {
                iconFile.set(project.file("packaging/icons/kelp_icon.ico"))
                menuGroup = "KELP"
            }
            macOS {
                iconFile.set(project.file("packaging/icons/kelp_icon.icns"))
            }
            modules(
                "java.sql",
                "java.naming",
                "java.management",
                "java.logging",
                "java.net.http",
                "jdk.unsupported",
                "jdk.crypto.ec"
            )
        }
    }
}
