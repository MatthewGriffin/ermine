package chat.stoat.platform

import kotlinx.coroutines.flow.StateFlow

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /** [notes] is Markdown. It is empty for releases without any, which only have a page at [notesUrl]. */
    data class Available(
        val version: String,
        val notesUrl: String,
        val notes: String = "",
        val manual: ManualInstall? = null,
    ) : UpdateState

    /** [percent] reaches 100 while the system is asked to install. */
    data class Downloading(val version: String, val percent: Int) : UpdateState
    data object Failed : UpdateState
}

/** For copies of the app that can't replace themselves. [command] installs the file from [url], if it takes one. */
data class ManualInstall(val url: String, val command: String? = null)

/** Updates the app from its published releases. */
interface AppUpdates {
    /** False for builds that do not know where their updates are published. */
    val isSupported: Boolean
    val state: StateFlow<UpdateState>

    /** For whenever the app is opened. Looks at most once an hour, and is silent unless there is an update. */
    fun checkQuietly()

    fun check()

    /** Downloads the available update and hands it to the system installer. */
    fun install()

    /** Clears a finished [result]. True for only one caller, who then tells the user about it. */
    fun acknowledge(result: UpdateState): Boolean

    /** Hides the available update, and doesn't offer that version by itself again for a day. */
    fun later()

    /** Hides the current state, and stops a download in progress. */
    fun dismiss()
}
