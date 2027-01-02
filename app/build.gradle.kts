import com.mikepenz.aboutlibraries.plugin.StrictMode
import io.sentry.android.gradle.instrumentation.logcat.LogcatLevel
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutlibraries)
    alias(libs.plugins.aboutlibraries.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.sentry.android)
    id("kotlin-parcelize")
}

fun property(fileName: String, propertyName: String, fallbackEnv: String? = null): String? {
    val propsFile = rootProject.file(fileName)
    if (propsFile.exists()) {
        val props = Properties()
        props.load(FileInputStream(propsFile))
        if (props[propertyName] != null) {
            return props[propertyName] as String?
        } else {
            logger.warn("Property '$propertyName' not found in '$fileName'. Attempting to use environment variable '$fallbackEnv'")
            if (fallbackEnv != null) {
                val env = System.getenv(fallbackEnv)
                if (env != null) {
                    return env
                } else {
                    logger.warn("Environment variable '$fallbackEnv' not found either. Returning null")
                }
            }
            return null
        }
    } else {
        logger.warn("Properties file '$fileName' not found. Attempting to use environment variable '$fallbackEnv'")
        if (fallbackEnv != null) {
            val env = System.getenv(fallbackEnv)
            if (env != null) {
                return env
            } else {
                logger.warn("Environment variable '$fallbackEnv' not found either. Returning null")
            }
        }
        return null
    }
}

// Calls property but with stoatbuild.properties as the first argument
fun buildproperty(propertyName: String, fallbackEnv: String? = null): String? {
    return property("stoatbuild.properties", propertyName, fallbackEnv)
}

// The Release workflow sets APP_VERSION from the version being released.
val appVersion = System.getenv("APP_VERSION")?.takeIf { it.isNotBlank() }
    ?: providers.gradleProperty("app.version").get()
val appVersionCode = appVersion.split(".").map(String::toInt).let { (major, minor, patch) ->
    require(minor < 100 && patch < 100) { "Minor and patch versions must be below 100" }
    major * 10_000 + minor * 100 + patch
}

// Where the app looks for updates. The Release workflow fills in the repository it runs in.
val updateFeed = buildproperty("update.feed", "RVX_UPDATE_FEED")?.takeIf { it.isNotBlank() }
    ?: buildproperty("update.repo", "RVX_UPDATE_REPO")?.takeIf { it.isNotBlank() }
        ?.let { "https://api.github.com/repos/$it/releases/latest" }
    ?: ""

android {
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    namespace = "chat.stoat"

    defaultConfig {
        applicationId = "io.github.erminechat"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = appVersionCode
        versionName = appVersion

        // Links to this host open in the app. It must also serve /.well-known/assetlinks.json.
        manifestPlaceholders["instanceHost"] =
            buildproperty("instance.host", "RVX_INSTANCE_HOST")?.takeIf { it.isNotBlank() }
                ?: "instance.invalid"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    fun com.android.build.api.dsl.ApplicationBuildType.allowHttp(allow: Boolean) {
        buildConfigField("boolean", "ALLOW_HTTP", allow.toString())
        manifestPlaceholders["networkSecurityConfig"] =
            if (allow) "@xml/network_security_config_http" else "@xml/network_security_config"
    }

    // Kept out of git. Updates only install over builds signed with the same key.
    fun signing(name: String, env: String) = property("keystore.local.properties", name, env)
    signing("storeFile", "SIGNING_STORE_FILE")?.let { path ->
        signingConfigs.create("release") {
            storeFile = file(path)
            storePassword = signing("storePassword", "SIGNING_STORE_PASSWORD")
            keyAlias = signing("keyAlias", "SIGNING_KEY_ALIAS")
            keyPassword = storePassword
        }
    }

    splits.abi {
        isEnable = true
        reset()
        include("arm64-v8a", "x86_64")
        isUniversalApk = false
    }

    buildTypes {
        release {
            buildConfigField("String", "UPDATE_FEED", "\"$updateFeed\"")
            allowHttp(buildproperty("build.allow_http", "RVX_ALLOW_HTTP") == "true")
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField(
                "String",
                "SENTRY_DSN",
                "\"${buildproperty("sentry.dsn", "RVX_SENTRY_DSN").orEmpty()}\""
            )
            buildConfigField(
                "String",
                "FLAVOUR_ID",
                "\"${buildproperty("build.flavour_id", "RVX_BUILD_FLAVOUR_ID") ?: "ZZUU"}\""
            )
        }

        debug {
            isPseudoLocalesEnabled = true
            // Installs beside the released app, so it cannot be updated to it.
            buildConfigField("String", "UPDATE_FEED", "\"\"")
            allowHttp(true)

            applicationIdSuffix = ".debug"
            versionNameSuffix = "+debug"
            resValue(
                "string",
                "app_name",
                buildproperty("build.debug.app_name", "RVX_DEBUG_APP_NAME")
                    ?.takeIf { it.isNotBlank() } ?: "Stoatmeal Debug"
            )

            buildConfigField(
                "String",
                "SENTRY_DSN",
                "\"${buildproperty("sentry.dsn", "RVX_SENTRY_DSN").orEmpty()}\""
            )
            buildConfigField(
                "String",
                "FLAVOUR_ID",
                "\"${buildproperty("build.flavour_id", "RVX_BUILD_FLAVOUR_ID") ?: "ZZUU"}\""
            )
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
        compose = true
        buildConfig = true
        resValues = true
    }
    packaging {
        // Compresses the native code, which makes the download a lot smaller. Android unpacks it when installing.
        jniLibs.useLegacyPackaging = true
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    androidResources {
        generateLocaleConfig = false
    }
    lint {
        abortOnError = false
        disable += "MissingTranslation"
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

sentry {
    autoUploadProguardMapping =
        buildproperty("sentry.upload_mappings", "RVX_SENTRY_UPLOAD_MAPPINGS") == "true"

    tracingInstrumentation {
        enabled = true

        logcat {
            enabled = true
            minLevel = LogcatLevel.WARNING
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:api"))
    implementation(project(":core:designsystem"))
    implementation(project(":shared"))
    implementation(libs.compose.multiplatform.resources)

    implementation(libs.android.core.ktx)
    implementation(libs.kotlin.reflect)

    implementation(libs.kotlin.serialization.json)
    implementation(libs.kotlin.serialization.cbor)
    implementation(libs.kotlin.datetime)

    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    testImplementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.compose.ui)
    implementation(libs.compose.ui.util)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.windowsizeclass)
    implementation(libs.compose.runtime.livedata)
    implementation(libs.reorderable)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.process)
    implementation(libs.activity.compose)

    implementation(libs.accompanist.permissions)

    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.logging)
    implementation(libs.ktor.client.contentnegotiation)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.serialization.kotlinx.json)


    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.glide)
    implementation(libs.glide.compose)
    ksp(libs.glide.ksp)

    implementation(libs.aboutlibraries.core)

    implementation(libs.sentry.android)
    implementation(libs.sentry.compose.android)

    implementation(libs.android.profileinstaller)
    implementation(libs.android.documentfile)
    implementation(libs.android.browser)
    implementation(libs.android.webkit)
    implementation(libs.android.core.telecom)
    implementation(libs.android.core.splashscreen)
    implementation(libs.android.appcompat)
    implementation(libs.android.material)
    implementation(libs.android.datastore)
    implementation(libs.android.datastore.preferences)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.muxer)
    implementation(libs.media3.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.media3.ui.compose.material3)

    implementation(libs.zoomable.image)
    implementation(libs.zoomable.image.glide)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.blur.materials)
    implementation(libs.haze.glass)
    implementation(libs.haze.glass.material3)

    implementation(libs.quickie.bundled)

    implementation(libs.sqldelight.android.driver)

    implementation(libs.livekit.android)
    implementation(libs.livekit.android.camerax)
    implementation(libs.livekit.android.compose)

    implementation(libs.unifiedpush.connector) {
        // Only its default key manager needs Tink, whose protobuf clashes with LiveKit's. PushKeys
        // replaces that key manager.
        exclude(group = "com.google.crypto.tink")
    }
    implementation(libs.unifiedpush.embedded.fcm)

    implementation(libs.shimmer)

    debugImplementation(libs.chucker)
    releaseImplementation(libs.chucker.noop)

    implementation(libs.kermit)

    implementation(libs.koin)
    implementation(libs.koin.compose.viewmodel)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    androidTestImplementation(libs.android.test.core)
    androidTestImplementation(libs.android.test.rules)
    androidTestImplementation(libs.android.test.espresso.core)
    androidTestImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.junit4)
}

aboutLibraries {
    license {
        strictMode = StrictMode.FAIL
        allowedLicenses.addAll(
            "Apache-2.0",
            "ASDKL",
            "BSD-2-Clause",
            "BSD-3-Clause", "The 3-Clause BSD License",
            "BSD License",
            "EPL-1.0",
            "MIT",
            "ML Kit Terms of Service",
            "OFL",
            "Public Domain"
        )
        additionalLicenses.addAll("ofl")
    }

    collect {
        includePlatform = true
        configPath = file("../compliance")
    }
}

abstract class GenerateLocaleConfig : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val composeResources: DirectoryProperty

    @get:Input
    abstract val defaultLocale: Property<String>

    @get:Input
    abstract val includePseudoLocales: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val qualified = composeResources.get().asFile
            .listFiles { file -> file.isDirectory && file.name.startsWith("values-") }
            .orEmpty()
            .filter { it.resolve("strings.xml").exists() }
            .map { it.name.removePrefix("values-").toLanguageTag() }
            .sorted()
        val pseudo = if (includePseudoLocales.get()) listOf("en-XA", "ar-XB") else emptyList()
        val locales = listOf(defaultLocale.get()) + qualified + pseudo

        val xml = outputDirectory.get().file("xml/locales_config.xml").asFile
        xml.parentFile.mkdirs()
        xml.writeText(
            buildString {
                appendLine("<locale-config xmlns:android=\"http://schemas.android.com/apk/res/android\">")
                locales.forEach { appendLine("    <locale android:name=\"$it\"/>") }
                appendLine("</locale-config>")
            }
        )
    }

    private fun String.toLanguageTag(): String = when {
        startsWith("b+") -> removePrefix("b+").replace('+', '-')
        contains("-r") -> replace("-r", "-")
        else -> this
    }
}

androidComponents {
    onVariants { variant ->
        val task = tasks.register<GenerateLocaleConfig>(
            "generate${variant.name.replaceFirstChar(Char::uppercase)}StoatLocaleConfig"
        ) {
            composeResources.set(rootProject.layout.projectDirectory.dir("shared/src/commonMain/composeResources"))
            defaultLocale.set(
                providers.fileContents(layout.projectDirectory.file("src/main/res/resources.properties"))
                    .asText
                    .map { text ->
                        Properties().apply { load(text.reader()) }
                            .getProperty("unqualifiedResLocale")
                    }
            )
            includePseudoLocales.set(variant.pseudoLocalesEnabled)
        }
        variant.sources.res?.addGeneratedSourceDirectory(
            task,
            GenerateLocaleConfig::outputDirectory
        )
    }
}
