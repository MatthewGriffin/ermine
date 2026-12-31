package chat.stoat.settings.providers

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chat.stoat.api.StoatAPIHost

/** The parts of the sticker tab that are folded away on this device. */
object FoldedStickersProvider {
    private const val KEY = "foldedStickers"
    private val kv get() = StoatAPIHost.storage.kvStorage

    var folded by mutableStateOf(emptySet<String>())
        private set
    private var loaded = false

    suspend fun load() {
        if (loaded) return
        folded = kv.get(KEY)?.split('\n')?.filter(String::isNotEmpty)?.toSet().orEmpty()
        loaded = true
    }

    suspend fun toggle(part: String) {
        folded = if (part in folded) folded - part else folded + part
        kv.set(KEY, folded.joinToString("\n"))
    }
}
