package chat.stoat.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val NOTES_END = "<!-- downloads -->"

/** The parts of a GitHub release that matter for updating. */
@Serializable
data class Release(
    @SerialName("tag_name") val tag: String,
    @SerialName("html_url") val page: String,
    val assets: List<Asset> = emptyList(),
    val body: String? = null,
) {
    @Serializable
    data class Asset(
        val name: String,
        val size: Long,
        @SerialName("browser_download_url") val url: String,
        val digest: String? = null,
    ) {
        val sha256: String?
            get() = digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
    }

    val version: String get() = tag.removePrefix("v")

    /** What changed. The release workflow puts it above a marker, and which file to download below. */
    val notes: String
        get() = body?.replace("\r\n", "\n")?.substringBefore(NOTES_END, "")?.trim().orEmpty()

    /** Same numbering as `appVersionCode` in the build script. Null for tags that are not versions. */
    val versionCode: Int? get() = versionCodeOf(version)

    /** The APK for the first of [abis] that has one. They are listed best first. */
    fun apkFor(abis: List<String>): Asset? =
        abis.firstNotNullOfOrNull { abi -> assets.firstOrNull { it.name.endsWith("-$abi.apk") } }
}

fun versionCodeOf(version: String): Int? {
    val parts = version.split(".").map { it.toIntOrNull() ?: return null }
    if (parts.size != 3 || parts.any { it < 0 } || parts[1] > 99 || parts[2] > 99) return null
    return parts[0] * 10_000 + parts[1] * 100 + parts[2]
}
