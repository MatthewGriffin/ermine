import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.net.URI
import java.security.MessageDigest
import java.util.HexFormat
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.aboutlibraries)
}

val appVersion = System.getenv("APP_VERSION")?.takeIf { it.isNotBlank() } ?: "1.0.0"

/** What the app calls itself. Tests of one version all have the same number, which says nothing about which one it is. */
val appLabel = System.getenv("APP_LABEL")?.takeIf { it.isNotBlank() } ?: appVersion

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
    implementation(libs.jna)
    implementation(libs.ffmpeg)
    implementation(libs.coil.compose)
    val natives = if (System.getProperty("os.name").startsWith("Windows")) "windows-x86_64" else "linux-x86_64"
    listOf(libs.ffmpeg, libs.javacpp).forEach { library ->
        runtimeOnly(variantOf(library) { classifier(natives) })
    }
    runtimeOnly(if (natives.startsWith("windows")) libs.ratex.windows else libs.ratex.linux)
    implementation(libs.kermit)
    implementation(libs.kotlin.serialization.json)
    implementation(libs.kotlin.serialization.protobuf)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.sqldelight.sqlite.driver)
    implementation(libs.android.datastore.preferences.core)
    implementation(libs.filekit.dialogs.compose)
    testImplementation(libs.junit4)
    testImplementation(libs.ratex)
}

aboutLibraries {
    collect { configPath = file("../compliance") }
    export { outputFile = layout.buildDirectory.file("licences-raw.json") }
}

// LiveKit's own engine for calls, see voice/CallEngine.kt. To update it, change the version and the
// checksums, and compare the numbers in voice/EngineMessages.kt with livekit-ffi/protocol.
abstract class FetchCallEngine : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Input abstract val system: Property<String>
    @get:Input abstract val library: Property<String>
    @get:OutputDirectory abstract val folder: DirectoryProperty

    @TaskAction
    fun fetch() {
        val zip = URI(url.get()).toURL().openStream().use { it.readBytes() }
        val found = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(zip))
        check(found == sha256.get()) { "The call engine isn't the expected file: $found" }
        val target = folder.get().asFile.resolve(system.get()).apply { deleteRecursively(); mkdirs() }
        val names = mapOf(library.get() to library.get(), "LICENSE.md" to "livekit_ffi-LICENSE.md")
        ZipInputStream(zip.inputStream()).use { input ->
            generateSequence { input.nextEntry }.forEach { entry ->
                names[entry.name]?.let { name -> target.resolve(name).outputStream().use(input::copyTo) }
            }
        }
        check(target.list()!!.size == names.size) { "The call engine is incomplete" }
    }
}

val callEngine = tasks.register<FetchCallEngine>("callEngine") {
    val windows = System.getProperty("os.name").startsWith("Windows")
    url = "https://github.com/livekit/rust-sdks/releases/download/livekit-ffi%2Fv0.20.0/" +
        "ffi-${if (windows) "windows" else "linux"}-x86_64.zip"
    sha256 = if (windows) "e204a03170d5697ccf76b16a69db035ed83295af11be5c56c47f83501953d3dc" else "4a0a1a9fc2250715dea141c3f281bff8a4f54995c127460d3f3478c77e6649dd"
    system = if (windows) "windows-x64" else "linux-x64"
    library = if (windows) "livekit_ffi.dll" else "liblivekit_ffi.so"
    folder = layout.buildDirectory.dir("call-engine")
}

compose.desktop {
    application {
        mainClass = "chat.stoat.desktop.MainKt"
        System.getenv("PACKAGING_JDK")?.let { javaHome = it }

        // Tells the app that it's a real build, see Main.kt
        jvmArgs("-Dermine.version=$appLabel", "--enable-native-access=ALL-UNNAMED")
        // Java would otherwise prepare for using a quarter of the computer's memory, and keep what it once needed
        jvmArgs("-Xmx1g", "-XX:G1PeriodicGCInterval=60000", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30")
        if (!System.getProperty("os.name").startsWith("Windows")) jvmArgs("-XX:TrimNativeHeapInterval=30000")
        // Where the app looks for updates. GitHub Actions sets it to the repository it runs in.
        System.getenv("GITHUB_REPOSITORY")?.takeIf { it.isNotBlank() }?.let {
            jvmArgs("-Dermine.updates=https://api.github.com/repos/$it/releases/latest")
        }

        nativeDistributions {
            packageName = "Stoatmeal"
            packageVersion = appVersion
            description = "Chat and voice for Stoat communities"
            vendor = "Stoatmeal"
            appResourcesRootDir = callEngine.flatMap { it.folder }
            modules("java.instrument", "java.management", "java.naming", "java.sql", "jdk.crypto.ec", "jdk.localedata", "jdk.security.auth", "jdk.unsupported")
            targetFormats(TargetFormat.Msi)
            linux { iconFile = project.file("icons/stoatmeal.png") }
            windows {
                iconFile = project.file("icons/stoatmeal.ico")
                perUserInstall = true
                // The app's name up to 1.1.0. Those versions open the app from here once they've updated it.
                installationPath = "Ermine"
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
    val packagedFiles = layout.buildDirectory.dir("compose/binaries/main/app/Stoatmeal/lib/app")
    tasks.matching { it.name == "createDistributable" }.configureEach {
        doLast {
            val folder = packagedFiles.get().asFile
            val settings = folder.resolve("Stoatmeal.cfg")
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
            "libraries" to (first["libraries"] as List<*>).map { library ->
                // Offered under several licences, of which this is the one used
                if ((library as Map<*, *>)["uniqueId"].toString().startsWith("org.bytedeco:")) library + ("licenses" to listOf("Apache-2.0"))
                else library
            } + (second["libraries"] as List<*>),
            "licenses" to (first["licenses"] as Map<*, *>) + (second["licenses"] as Map<*, *>),
        )
        output.get().file("licences.json").asFile.writeText(JsonOutput.toJson(all))
    }
}
sourceSets.main { resources.srcDir(listLicences) }

tasks.test {
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    val folder = callEngine.flatMap { it.folder.dir(it.system) }
    inputs.dir(folder)

    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dermine.call.engine=${folder.get().asFile}") })
}

// Without this, the app spends most of its start on reading and checking thousands of classes, every time.
// Java can keep them ready in a file instead. Which ones is in startup-classes.gz, made by startup-classes.sh.
// Java only uses the file if the app's libraries still have the same size and date.
val startupCache = tasks.register("startupCache") {
    dependsOn("createDistributable")
    val app = layout.buildDirectory.dir("compose/binaries/main/app/Stoatmeal")
    val classes = layout.projectDirectory.file("startup-classes.gz")
    inputs.file(classes)
    outputs.upToDateWhen { false }
    doLast {
        val windows = System.getProperty("os.name").startsWith("Windows")
        val root = app.get().asFile
        val libraries = root.resolve(if (windows) "app" else "lib/app")
        // Flatpak turns every date into 0. The Windows installer can't go back further than 1980,
        // and shifts the date by the time zone, which the app puts right (WINDOWS_LIBRARY_DATE).
        val date = if (windows) 1_577_880_000_000 else 0
        libraries.listFiles { file -> file.extension == "jar" }!!.forEach { check(it.setLastModified(date)) { "No new date for $it" } }

        val cache = libraries.resolve("startup.jsa").apply { delete() }
        val settings = libraries.resolve("Stoatmeal.cfg")
        val option = "java-options=-XX:SharedArchiveFile=\$APPDIR/startup.jsa"
        val lines = settings.readLines().filter { it != option }
        // Java carries on with the app once it's done, which would open a window here
        settings.writeText(lines.joinToString("\n", postfix = "\n") {
            if (it.startsWith("app.mainclass=")) "app.mainclass=chat.stoat.desktop.StartupCacheKt" else it
        })

        val list = temporaryDir.resolve("classes.txt")
        GZIPInputStream(classes.asFile.inputStream()).use { from -> list.outputStream().use { from.copyTo(it) } }
        // Nothing else can be loaded anymore by then
        list.appendText("chat/stoat/desktop/StartupCacheKt\n")
        val log = temporaryDir.resolve("log.txt")
        // With the app's own program and settings, as the file has to match them
        val process = ProcessBuilder(root.resolve(if (windows) "Stoatmeal.exe" else "bin/Stoatmeal").path)
            .redirectErrorStream(true).redirectOutput(log)
            .apply {
                environment()["JAVA_TOOL_OPTIONS"] = "-Xshare:dump \"-XX:SharedClassListFile=$list\" \"-XX:SharedArchiveFile=$cache\""
                // Should the app itself ever start here, it mustn't find a screen or anyone's login
                environment() -= listOf("DISPLAY", "WAYLAND_DISPLAY", "DBUS_SESSION_BUS_ADDRESS")
                for (name in listOf("HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME", "XDG_CONFIG_HOME", "APPDATA")) {
                    environment()[name] = temporaryDir.path
                }
            }
            .start()
        check(process.waitFor(5, TimeUnit.MINUTES) && process.exitValue() == 0 && cache.length() > 0) {
            process.destroyForcibly()
            "No startup cache: " + log.readLines().takeLast(20).joinToString("\n")
        }
        settings.writeText((lines + option).joinToString("\n", postfix = "\n"))

        // What versions up to 1.1.0 open after an update, and what people have pinned to their taskbar
        if (windows) {
            root.resolve("Stoatmeal.exe").copyTo(root.resolve("Ermine.exe"), overwrite = true)
            settings.copyTo(libraries.resolve("Ermine.cfg"), overwrite = true)
        }
    }
}
tasks.withType<AbstractJPackageTask>().matching { it.name == "packageMsi" }.configureEach {
    dependsOn(startupCache)
    appImage.set(layout.buildDirectory.dir("compose/binaries/main/app"))
}
