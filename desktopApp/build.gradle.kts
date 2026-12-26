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
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutinesSwing)
    implementation(libs.jna)
    implementation(libs.jna.platform)

    implementation(libs.compose.uiToolingPreview)

    testImplementation(libs.kotlin.testJunit)
}

val desktopPackageVersion = providers.gradleProperty("kelpDesktopPackageVersion").orNull ?: "7.0.0"
val runtimeResourcesDir = project.layout.projectDirectory.dir("packaging/runtime-resources")

compose.desktop {
    application {
        mainClass = "page.kelp.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8")

        nativeDistributions {
            targetFormats(
                TargetFormat.Dmg,
                TargetFormat.Msi,
                TargetFormat.Deb,
                TargetFormat.Rpm,
                TargetFormat.AppImage
            )
            packageName = "KELP"
            packageVersion = desktopPackageVersion
            description = "KELP 7 Beta - Neutral Open-Source Media Center"
            vendor = "KELP"
            copyright = "© 2026 KELP"
            licenseFile.set(rootProject.file("LICENSE"))

            if (runtimeResourcesDir.asFile.isDirectory) {
                appResourcesRootDir.set(runtimeResourcesDir)
            }

            linux {
                packageName = "kelp"
                iconFile.set(project.file("src/main/resources/icons/kelp_icon.png"))
                menuGroup = "AudioVideo"
                appCategory = "AudioVideo"
                shortcut = true
                debMaintainer = "KELP Contributors <dev@kelp.page>"
                debPackageVersion = desktopPackageVersion
                rpmPackageVersion = desktopPackageVersion
            }
            windows {
                iconFile.set(project.file("packaging/icons/kelp_icon.ico"))
                menuGroup = "KELP"
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
                // Stable upgrade UUID so 7.0.0-beta.x -> 7.0.0 MSI upgrades replace in-place cleanly
                upgradeUuid = "b8c4e7a2-5f31-4d9c-9a6e-7000be1a4f21"
            }
            macOS {
                bundleID = "page.kelp.desktop"
                iconFile.set(project.file("packaging/icons/kelp_icon.icns"))
            }
            modules(
                "java.sql",
                "java.xml",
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
