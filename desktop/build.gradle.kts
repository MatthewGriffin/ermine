import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.aboutlibraries)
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
    implementation(libs.compose.multiplatform.resources)
    implementation(libs.dbus.java)
    implementation(libs.dbus.java.unixsocket)
    implementation(libs.kermit)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.sqldelight.sqlite.driver)
    implementation(libs.android.datastore.preferences.core)
    implementation(libs.filekit.dialogs.compose)
    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.serialization.json)
}

aboutLibraries {
    collect { configPath = file("../compliance") }
    export { outputFile = layout.buildDirectory.file("licences-raw.json") }
}

compose.desktop {
    application {
        mainClass = "chat.stoat.desktop.MainKt"
        System.getenv("PACKAGING_JDK")?.let { javaHome = it }

        // Tells the app that it's a real build, see Main.kt
        jvmArgs("-Dermine.version=$appVersion", "--enable-native-access=ALL-UNNAMED")

        nativeDistributions {
            packageName = "Ermine"
            packageVersion = appVersion
            description = "Chat and voice for Stoat communities"
            vendor = "Ermine"
            modules("java.instrument", "java.management", "java.naming", "java.sql", "jdk.crypto.ec", "jdk.localedata", "jdk.security.auth", "jdk.unsupported")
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

// Launchers from before Java 27 crash on Linux when their list of files is long and the system is
// short on room for pipes (JDK-8380085). So the list goes into a file of its own, which Java reads.
if (System.getProperty("os.name") == "Linux") {
    val packagedFiles = layout.buildDirectory.dir("compose/binaries/main/app/Ermine/lib/app")
    tasks.matching { it.name == "createDistributable" }.configureEach {
        doLast {
            val folder = packagedFiles.get().asFile
            val settings = folder.resolve("Ermine.cfg")
            val prefix = "app.classpath=\$APPDIR/"
            val (files, rest) = settings.readLines().partition { it.startsWith(prefix) }
            val manifest = Manifest().apply {
                mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
                mainAttributes[Attributes.Name.CLASS_PATH] = files.joinToString(" ") { it.removePrefix(prefix) }
            }
            JarOutputStream(folder.resolve("classpath.jar").outputStream(), manifest).close()
            settings.writeText(
                rest.joinToString("\n", postfix = "\n") {
                    if (it == "[Application]") "$it\n${prefix}classpath.jar" else it
                }
            )
            check(files.size > 1 && settings.length() < 2_000) { "The launcher's list of files is still long" }
        }
    }
}

// The same list as on Android, see GenerateLocaleConfig in app/build.gradle.kts
val listLanguages = tasks.register("listLanguages") {
    val folders = rootProject.layout.projectDirectory.dir("shared/src/commonMain/composeResources").asFileTree
        .matching { include("values-*/strings.xml") }
    val output = layout.buildDirectory.dir("generated/languages")
    inputs.files(folders)
    outputs.dir(output)
    doLast {
        val tags = folders.files.map { file ->
            val name = file.parentFile.name.removePrefix("values-")
            if (name.startsWith("b+")) name.removePrefix("b+").replace('+', '-') else name.replace("-r", "-")
        }
        output.get().file("languages.txt").asFile.writeText((listOf("en-GB") + tags.sorted()).joinToString("\n"))
    }
}
sourceSets.main { resources.srcDir(listLanguages) }

// What the plugin finds, and what comes with the app without being a library
val listLicences = tasks.register("listLicences") {
    val found = layout.buildDirectory.file("licences-raw.json")
    val shipped = layout.projectDirectory.file("compliance/shipped.json")
    val output = layout.buildDirectory.dir("generated/licences")
    dependsOn("exportLibraryDefinitions")
    inputs.files(found, shipped)
    outputs.dir(output)
    doLast {
        val (first, second) = listOf(found.get(), shipped).map { JsonSlurper().parse(it.asFile) as Map<*, *> }
        val all = mapOf(
            "libraries" to (first["libraries"] as List<*>) + (second["libraries"] as List<*>),
            "licenses" to (first["licenses"] as Map<*, *>) + (second["licenses"] as Map<*, *>),
        )
        output.get().file("licences.json").asFile.writeText(JsonOutput.toJson(all))
    }
}
sourceSets.main { resources.srcDir(listLicences) }
