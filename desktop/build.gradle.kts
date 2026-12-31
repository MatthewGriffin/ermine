import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

val appVersion = System.getenv("APP_VERSION")?.takeIf { it.isNotBlank() } ?: "1.0.0"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:api"))
    implementation(project(":core:designsystem"))
    implementation(project(":shared"))

    implementation(compose.desktop.currentOs)
    implementation(libs.compose.multiplatform.material3)
    implementation(libs.compose.multiplatform.material3.windowsizeclass)
    implementation(libs.kotlin.coroutines.swing)
    implementation(libs.koin.compose.viewmodel)
    implementation(libs.jbr.api)
    implementation(libs.kermit)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.sqldelight.sqlite.driver)
    implementation(libs.android.datastore.preferences.core)
    implementation(libs.filekit.dialogs.compose)
    testImplementation(libs.junit4)
}

compose.desktop {
    application {
        mainClass = "chat.stoat.desktop.MainKt"
        // The launcher that Java 21 packages crashes on some Linux systems
        System.getenv("PACKAGING_JDK")?.let { javaHome = it }

        // Tells the app that it's a real build, see Main.kt
        jvmArgs("-Dermine.version=$appVersion", "--enable-native-access=ALL-UNNAMED")

        nativeDistributions {
            packageName = "Ermine"
            packageVersion = appVersion
            description = "Chat and voice for Stoat communities"
            vendor = "Ermine"
            modules("java.instrument", "java.management", "java.naming", "java.sql", "jdk.crypto.ec", "jdk.unsupported")
            targetFormats(TargetFormat.Msi)
            linux { iconFile = project.file("icons/ermine.png") }
            windows {
                iconFile = project.file("icons/ermine.ico")
                perUserInstall = true
                menu = true
                shortcut = true
                // Never change this, it's how an update finds the installed copy
                upgradeUuid = "a7d62198-475a-4ca4-8fb7-877f2f902bb3"
            }
        }

        buildTypes.release.proguard {
            configurationFiles.from(project.file("proguard-rules.pro"))
            // FIXME: ProGuard's optimizer emits weird bytecode for large composables
            optimize.set(false)
        }
    }
}
