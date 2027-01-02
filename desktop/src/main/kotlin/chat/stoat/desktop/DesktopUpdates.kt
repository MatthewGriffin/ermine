package chat.stoat.desktop

import chat.stoat.persistence.KVStorage
import chat.stoat.platform.ManualInstall
import chat.stoat.update.GitHubUpdates
import chat.stoat.update.Release
import chat.stoat.update.versionCodeOf
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** How this copy of the app was installed. [suffix] is how the name of its download ends. */
internal enum class Packaging(val suffix: String) {
    Msi("-windows-x64.msi"),
    AppImage("-linux-x64.AppImage"),
    Flatpak("-linux-x64.flatpak"),
    Rpm("-linux-x64.rpm"),
    Tar("-linux-x64.tar.gz");

    companion object {
        fun of(isWindows: Boolean, isFlatpak: Boolean, appImage: String?, launcher: String): Packaging = when {
            isWindows -> Msi
            isFlatpak -> Flatpak
            appImage != null -> AppImage
            launcher.startsWith("/opt/stoatmeal/") -> Rpm
            else -> Tar
        }
    }
}

/** What installs [file] over the running Flatpak. [info] is the sandbox's own description of itself. */
internal fun flatpakCommand(file: String, info: String): String {
    val isForEveryone = info.lineSequence().any { it.startsWith("app-path=/var/lib/flatpak/") }
    return "flatpak install -y ${if (isForEveryone) "--system" else "--user"} --reinstall ~/Downloads/$file"
}

/** Updates an installed desktop app. [quit] ends the app, as it can't be replaced while it runs. */
class DesktopUpdates(
    storage: KVStorage,
    version: String?,
    downloads: File,
    private val feed: String = System.getProperty("ermine.updates").orEmpty(),
    private val quit: () -> Unit,
) : GitHubUpdates(
    storage = storage,
    // Tests of a version are called something like 1.0.1-test2, and aren't older than it
    feed = if (version?.let { versionCodeOf(it.substringBefore('-')) } == null) "" else feed,
    currentVersionCode = version?.let { versionCodeOf(it.substringBefore('-')) } ?: 0,
    allowHttp = feed.startsWith("http://localhost:"),
    downloads = downloads,
    checkOnStart = true,
) {
    private val launcher = System.getProperty("jpackage.app-path").orEmpty()
    private val appImage = System.getenv("APPIMAGE")?.let(::File)
    private val flatpakInfo = File("/.flatpak-info")
    private val packaging = Packaging.of(
        isWindows = System.getProperty("os.name").startsWith("Windows"),
        isFlatpak = flatpakInfo.exists(),
        appImage = appImage?.path,
        launcher = launcher,
    )

    override fun assetOf(release: Release) = release.assets.firstOrNull { it.name.endsWith(packaging.suffix) }

    override fun manualInstall(asset: Release.Asset): ManualInstall? = when (packaging) {
        Packaging.Msi -> null
        Packaging.AppImage -> ManualInstall(asset.url).takeUnless { canReplace(appImage!!) }
        Packaging.Flatpak -> ManualInstall(asset.url, flatpakCommand(asset.name, flatpakInfo.readText()))
        Packaging.Rpm, Packaging.Tar -> ManualInstall(asset.url)
    }

    private fun canReplace(file: File) = file.isFile && Files.isWritable(file.absoluteFile.parentFile.toPath())

    override suspend fun install(release: Release) {
        val file = download(release, checkNotNull(assetOf(release)))
        when (packaging) {
            Packaging.Msi -> runInstaller(file)
            Packaging.AppImage -> replaceAppImage(file, appImage!!.canonicalFile)
            else -> throw IOException("This copy can't replace itself")
        }
        quit()
    }

    private fun runInstaller(msi: File) {
        val script = File(msi.parentFile, "install-update.ps1")
        DesktopUpdates::class.java.getResourceAsStream("/install-update.ps1")!!.use { input ->
            script.outputStream().use(input::copyTo)
        }
        start(
            listOf(
                "powershell.exe", "-NoProfile", "-WindowStyle", "Hidden",
                "-ExecutionPolicy", "Bypass", "-File", script.path,
            ),
            mapOf("ERMINE_MSI" to msi.path, "ERMINE_EXE" to launcher),
        )
    }

    private fun replaceAppImage(update: File, current: File) {
        // Beside the old one first, as only a move within a drive can't be left half done
        val beside = File(current.parentFile, ".${current.name}.update")
        try {
            update.copyTo(beside, overwrite = true)
            if (!beside.setExecutable(true, false)) throw IOException("Can't make it executable")
            Files.move(beside.toPath(), current.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            beside.delete()
        }
        update.delete()
        start(
            listOf("sh", "-c", "while kill -0 \"\$ERMINE_PID\"; do sleep 0.2; done; exec \"\$ERMINE_EXE\""),
            mapOf("ERMINE_EXE" to current.path),
        )
    }

    /** Runs [command], which goes on after this app has closed. */
    private fun start(command: List<String>, environment: Map<String, String>) {
        ProcessBuilder(command)
            .directory(File(System.getProperty("user.home")))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .apply {
                // Left by the launcher of this copy. They stop the launcher of the next one from working.
                environment() -= setOf("_JPACKAGE_LAUNCHER", "LD_LIBRARY_PATH")
                environment().putAll(environment)
                environment()["ERMINE_PID"] = ProcessHandle.current().pid().toString()
            }
            .start()
    }
}
