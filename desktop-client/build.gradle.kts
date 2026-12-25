import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}

group = "cn.com.zhangfuxing.filehub"
version = "1.0.0"

val appVersionName = "1.0.0"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")

    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")

    // VLCJ 仅依赖 libVLC 动态库，视频播放由本机/随包携带的 VLC 提供（详见 README）
    implementation("uk.co.caprica:vlcj:4.12.1")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "cn.com.zhangfuxing.filehub.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb, TargetFormat.AppImage)
            packageName = "FileHub Desktop"
            packageVersion = appVersionName
            description = "FileHub 文件管理桌面客户端"
            vendor = "zhangfuxing"
            copyright = "© 2026 zhangfuxing"

            // java.desktop 用于 AWT/Swing（文件选择框、VLCJ 画布），其余为运行时常用模块
            modules("java.desktop", "java.logging", "java.naming", "jdk.unsupported", "jdk.crypto.ec")

            windows {
                iconFile.set(project.file("icons/file-hub.ico"))
                menuGroup = "FileHub"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                upgradeUuid = "0f0f1f4e-6f0b-4d0e-9a5e-2f3f7c1a9b21"
            }
            linux {
                iconFile.set(project.file("icons/file-hub.png"))
                shortcut = true
                menuGroup = "Utility"
                appCategory = "Utility"
                packageName = "file-hub-desktop"
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    useJUnit()
    testLogging {
        events("passed", "failed", "skipped")
    }
}
