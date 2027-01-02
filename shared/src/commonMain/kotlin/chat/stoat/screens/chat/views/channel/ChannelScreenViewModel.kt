package chat.stoat.screens.chat.views.channel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.util.fastDistinctBy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import chat.stoat.api.StoatAPI
import chat.stoat.api.StoatJson
import chat.stoat.api.internals.ChannelUtils
import chat.stoat.api.internals.PermissionBit
import chat.stoat.api.internals.Roles
import chat.stoat.api.internals.SpecialUsers
import chat.stoat.api.internals.ULID
import chat.stoat.api.internals.has
import chat.stoat.api.realtime.RealtimeSocket
import chat.stoat.api.realtime.RealtimeSocketFrames
import chat.stoat.api.realtime.frames.receivable.ChannelDeleteFrame
import chat.stoat.api.realtime.frames.receivable.ChannelStartTypingFrame
import chat.stoat.api.realtime.frames.receivable.ChannelStopTypingFrame
import chat.stoat.api.realtime.frames.receivable.MessageAppendFrame
import chat.stoat.api.realtime.frames.receivable.MessageDeleteFrame
import chat.stoat.api.realtime.frames.receivable.MessageFrame
import chat.stoat.api.realtime.frames.receivable.MessageReactFrame
import chat.stoat.api.realtime.frames.receivable.MessageUnreactFrame
import chat.stoat.api.realtime.frames.receivable.MessageUpdateFrame
import chat.stoat.api.realtime.frames.receivable.clearFields
import chat.stoat.api.routes.channel.SendMessageReply
import chat.stoat.api.routes.channel.editMessage
import chat.stoat.api.routes.channel.fetchMessagesFromChannel
import chat.stoat.api.routes.channel.sendMessage
import chat.stoat.api.routes.custom.OwnCharacter
import chat.stoat.api.routes.custom.fetchOwnCharacters
import chat.stoat.api.routes.custom.speakerOf
import chat.stoat.api.routes.microservices.autumn.discardUpload
import chat.stoat.api.routes.microservices.gifbox.GifboxApi
import chat.stoat.api.routes.microservices.gifbox.GifboxGif
import chat.stoat.api.routes.misc.maxAttachmentsPerMessage
import chat.stoat.api.routes.server.fetchMember
import chat.stoat.api.routes.user.addUserIfUnknown
import chat.stoat.api.settings.GeoStateProvider
import chat.stoat.callbacks.Action
import chat.stoat.callbacks.ActionChannel
import chat.stoat.callbacks.UiCallback
import chat.stoat.callbacks.UiCallbacks
import chat.stoat.composables.emoji.ComposerPickerTab
import chat.stoat.composables.generic.uploadAttachment
import chat.stoat.composables.generic.uploadErrorMessage
import chat.stoat.composables.markdown.prose.prepareChatMarkdownMath
import chat.stoat.core.model.schemas.Channel
import chat.stoat.core.model.schemas.Masquerade
import chat.stoat.core.model.schemas.Message
import chat.stoat.internals.FileArgs
import chat.stoat.internals.text.MessageProcessor
import chat.stoat.internals.text.stripPUAChars
import chat.stoat.markdown.StoatMarkdownFlavour
import chat.stoat.markdown.messageMarkup
import chat.stoat.persistence.KVStorage
import chat.stoat.screens.chat.ChatRouterDestination
import chat.stoat.settings.providers.AgeGateUnlockedStorageProvider
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.message_field_denied_generic
import chat.stoat.shared.resources.message_field_denied_no_permission
import chat.stoat.shared.resources.message_field_denied_platform_moderation
import chat.stoat.shared.resources.typing_blank
import co.touchlab.kermit.Logger
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.parseMarkdownFlow
import io.ktor.http.ContentType
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

class ChannelScreenViewModel(
    private val kvStorage: KVStorage,
) : ViewModel() {
    companion object {
        private val TYPING_INDICATOR_TIMEOUT = 10.seconds
        private const val PICKER_TAB_KEY = "composerPickerTab"
    }

    val items = mutableStateListOf<ChannelScreenItem>()
    val typingUsers = mutableStateListOf<String>()
    private val typingExpiryJobs = mutableMapOf<String, Job>()

    var channelId by mutableStateOf<String?>(null)
    val channel: Channel?
        get() = channelId?.let { StoatAPI.channelCache[it] }

    /** Kept after the channel leaves the cache, so removal can navigate back to its server. */
    private var channelServerId: String? = null

    /** Users already looked up for mentions, so a missing or deleted user isn't asked for again. */
    private val mentionLookups = mutableSetOf<String>()

    var activePane by mutableStateOf<ChannelScreenActivePane>(ChannelScreenActivePane.None)
    var keyboardHeight by mutableIntStateOf(0)

    // Setting [initialTextFieldValue] causes the text field to switch value.
    // However [initialTextFieldValue] gets de-synced with the actual text field value when the user types.
    // For a field that keeps track of the actual text field value, see [draftContent].
    // Setting [draftContent] does not cause the text field to switch value.
    // Note that if [initialTextFieldValue] is set to the same value it has now, the text field will not switch value.
    // Set [initialTextFieldValueDirtyMarker] to a new value to force the text field to switch value.
    var initialTextFieldValue by mutableStateOf("")
    var initialTextFieldValueDirtyMarker by mutableStateOf("")
    var draftContent by mutableStateOf("")
    val draftAttachments = mutableStateListOf<FileArgs>()
    val draftReplyTo = mutableStateListOf<SendMessageReply>()
    /** A message whose files are on their way. It belongs to its channel, whichever one is open meanwhile. */
    private class Upload(val job: Job?, val draft: Unsent?) {
        var progress by mutableStateOf(0f)
    }

    private val uploads = mutableStateMapOf<String, Upload>()

    val attachmentUploadProgress: Float
        get() = uploads[channelId]?.progress ?: 0f
    var uploadError by mutableStateOf<String?>(null)

    var didInitialChannelFetch by mutableStateOf(false)
    var canLoadOlder by mutableStateOf(false)
        private set
    var canLoadNewer by mutableStateOf(false)
        private set
    var isInitialLoading by mutableStateOf(false)
        private set
    var isJumpLoading by mutableStateOf(false)
        private set
    var isLoadingOlder by mutableStateOf(false)
        private set
    var isLoadingNewer by mutableStateOf(false)
        private set
    var hasUnseenNewMessages by mutableStateOf(false)
        private set
    var scrollRequest by mutableStateOf<ChannelScrollRequest?>(null)
        private set
    var jumpFailure by mutableStateOf<MessageJumpFailure?>(null)
        private set

    var ensuredSelfMember by mutableStateOf(false)

    var denyMessageField by mutableStateOf(false)
    var denyMessageFieldReasonResource by mutableStateOf(Res.string.typing_blank)

    var editingMessage by mutableStateOf<String?>(null)
    /** The channels a message is being sent to right now. */
    private val sending = mutableStateMapOf<String, Unit>()

    val isSending: Boolean
        get() = channelId in sending

    var ageGateUnlocked by mutableStateOf<Boolean?>(null)
    var showGeoGate by mutableStateOf(false)

    var pickerTab by mutableStateOf(ComposerPickerTab.Emoji)
        private set

    init {
        viewModelScope.launch {
            keyboardHeight = kvStorage.getInt("keyboardHeight") ?: 900 // reasonable default for now
        }
        viewModelScope.launch {
            pickerTab = ComposerPickerTab.entries.find { it.name == kvStorage.get(PICKER_TAB_KEY) }
                ?: ComposerPickerTab.Emoji
        }
        viewModelScope.launch {
            listenToWsEvents()
        }
    }

    /** What is new in this chat, for the line and the banner. */
    val newMessages = NewMessages(items)

    /** Whether someone has the app in front of them. Without that, nothing counts as read. */
    var isLookedAt = false

    /** The latest messages of chats that were open before, so that going back to one needn't wait. */
    private val recentChats = RecentChats()

    private var loadMessagesJob: Job? = null
    private var requestSequence = 0L

    /** The characters this person can post as. */
    var characters by mutableStateOf<List<OwnCharacter>>(emptyList())
        private set

    /** Who messages in this channel come from, by name. Null for the person themselves. */
    private var speakerName by mutableStateOf<String?>(null)
    val speaker get() = characters.takeIf { canUseCharacters }?.find { it.name == speakerName }

    var canUseCharacters by mutableStateOf(false)
        private set

    fun loadCharacters() {
        viewModelScope.launch { characters = fetchOwnCharacters() }
    }

    fun speakAs(character: OwnCharacter?) {
        speakerName = character?.name
        val key = "speaker/${channel?.id ?: return}"
        viewModelScope.launch { if (character == null) kvStorage.remove(key) else kvStorage.set(key, character.name) }
    }

    fun switchChannel(id: String) {
        // Reset state
        this.loadMessagesJob?.cancel()
        this.stopTypingJob?.cancel()
        stopTyping(channelId)
        clearAllTypingUsers()
        requestSequence++
        channelId?.let { left -> if (didInitialChannelFetch && !canLoadNewer) recentChats.keep(left, items) }
        newMessages.start(
            readUpTo = StoatAPI.unreads.lastRead(id)
                ?.takeIf { read -> StoatAPI.channelCache[id]?.lastMessageID?.let { it > read } == true },
        )
        this.channelId = id
        this.channelServerId = StoatAPI.channelCache[id]?.server
        items.clear()
        val remembered = recentChats[id]
        if (remembered == null) items.add(ChannelScreenItem.Loading) else updateItems(id) { remembered }
        this.activePane = ChannelScreenActivePane.None
        typingUsers.clear()
        this.didInitialChannelFetch = false
        this.canLoadOlder = false
        this.canLoadNewer = false
        this.isInitialLoading = true
        this.isJumpLoading = false
        this.isLoadingOlder = false
        this.isLoadingNewer = false
        this.hasUnseenNewMessages = false
        this.scrollRequest = null
        this.jumpFailure = null
        this.ensuredSelfMember = false
        this.denyMessageField = false
        this.denyMessageFieldReasonResource = Res.string.typing_blank
        this.editingMessage = null
        this.ageGateUnlocked = channel?.nsfw != true
        this.showGeoGate = when {
            channel?.nsfw == true && GeoStateProvider.geoState?.isAgeRestrictedGeo == true -> true
            else -> false
        }
        viewModelScope.launch {
            if (ageGateUnlocked != true) {
                ageGateUnlocked = AgeGateUnlockedStorageProvider.getAgeGateUnlocked()
            }
        }

        viewModelScope.launch {
            val draft = kvStorage.get("draftContent/$id") ?: ""
            if (channelId == id) putDraftContent(draft, true)
            val speaker = kvStorage.get("speaker/$id")
            if (channelId == id) speakerName = speaker
        }
        // Never the last channel's, as the message would come from the wrong one
        this.speakerName = null
        this.canUseCharacters = false
        loadCharacters()
        draftAttachments.clear()
        draftReplyTo.clear()
        (uploads[id]?.draft ?: returned.remove(id))?.let {
            draftAttachments.addAll(it.files)
            draftReplyTo.addAll(it.replies)
        }

        viewModelScope.launch {
            ensureSelfHasMember()
            denyMessageFieldIfNeeded()
        }

        this.loadLatest(markLastAsRead = true)
    }

    suspend fun unlockAgeGate() {
        AgeGateUnlockedStorageProvider.setAgeGateUnlocked(true)
        ageGateUnlocked = true
    }

    private suspend fun ensureSelfHasMember() {
        channel?.server?.let { serverId ->
            StoatAPI.selfId?.let { selfId ->
                if (!StoatAPI.members.hasMember(serverId, selfId)) {
                    try {
                        fetchMember(serverId, selfId)
                    } catch (e: Exception) {
                        Logger.withTag("ChannelScreenViewModel").e("Failed to fetch member", e)
                    }
                }

                ensuredSelfMember = true
            }
        }
    }

    private fun refreshTypingUser(userId: String) {
        if (userId == StoatAPI.selfId) return

        if (!typingUsers.contains(userId)) {
            typingUsers.add(userId)
        }
        typingExpiryJobs.remove(userId)?.cancel()
        typingExpiryJobs[userId] = viewModelScope.launch {
            delay(TYPING_INDICATOR_TIMEOUT)
            typingUsers.remove(userId)
            typingExpiryJobs.remove(userId)
        }
    }

    private fun clearTypingUser(userId: String) {
        typingExpiryJobs.remove(userId)?.cancel()
        typingUsers.remove(userId)
    }

    private fun clearAllTypingUsers() {
        typingExpiryJobs.values.forEach(Job::cancel)
        typingExpiryJobs.clear()
        typingUsers.clear()
    }

    private suspend fun denyMessageFieldIfNeeded() {
        if (channel == null) return

        val selfUser = StoatAPI.userCache[StoatAPI.selfId] ?: return
        val selfMember = if (channel!!.server == null) {
            null
        } else {
            channel?.server?.let { serverId ->
                try {
                    StoatAPI.members.getMember(serverId, selfUser.id!!) ?: fetchMember(
                        serverId,
                        selfUser.id!!
                    )
                } catch (e: Exception) {
                    Logger.withTag("ChannelScreenViewModel").e("Failed to fetch member", e)
                    null
                }
            }
        }

        val permission = Roles.permissionFor(channel!!, selfUser, selfMember)
        val canSend = permission has PermissionBit.SendMessage
        canUseCharacters = permission has PermissionBit.Masquerade

        val partnerId = ChannelUtils.resolveDMPartner(channel!!)

        denyMessageField = when {
            partnerId == SpecialUsers.PLATFORM_MODERATION_USER -> true
            !canSend -> true
            else -> false
        }

        denyMessageFieldReasonResource = when {
            partnerId == SpecialUsers.PLATFORM_MODERATION_USER -> Res.string.message_field_denied_platform_moderation
            !canSend -> Res.string.message_field_denied_no_permission
            else -> Res.string.message_field_denied_generic
        }
    }

    fun putAtCursorPosition(text: String) {
        putDraftContent(draftContent + text, true)
    }

    private var lastSentBeginTyping: Instant? = null

    private fun startTyping() {
        if (editingMessage != null) return
        val targetChannelId = channel?.id ?: return
        if (lastSentBeginTyping != null) {
            val diff = Clock.System.now() - lastSentBeginTyping!!
            if (diff.inWholeSeconds < 1) return
        }

        viewModelScope.launch {
            try {
                RealtimeSocket.beginTyping(targetChannelId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("ChannelScreenViewModel").e { "Failed to begin typing:\n${e.stackTraceToString()}" }
            }
        }

        lastSentBeginTyping = Clock.System.now()
    }

    private var stopTypingJob: Job? = null

    private fun queueStopTyping() {
        stopTypingJob = viewModelScope.launch {
            delay(5.seconds)
            stopTypingJob = null
            stopTyping()
        }
    }

    private fun stopTyping(targetChannelId: String? = channel?.id) {
        lastSentBeginTyping = null
        if (editingMessage != null) return
        if (targetChannelId == null) return

        viewModelScope.launch {
            try {
                RealtimeSocket.endTyping(targetChannelId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("ChannelScreenViewModel").e { "Failed to end typing:\n${e.stackTraceToString()}" }
            }
        }
    }

    private suspend fun parseAst(content: String?): State? =
        content?.takeIf { it.isNotBlank() }?.let { c ->
            val prepared = injectMassMentionMarkers(messageMarkup(c.stripPUAChars()))
            parseMarkdownFlow(prepared, flavour = StoatMarkdownFlavour(prepared))
                .first { it !is State.Loading }
                .also { prepareChatMarkdownMath(it) }
        }

    // Replaces @everyone/@online with <@EVERYONE>/<@ONLINE> outside code blocks and inline code spans.
    private fun injectMassMentionMarkers(content: String): String {
        val sb = StringBuilder(content.length)
        var i = 0
        var inFence = false
        var inCodeSpan = false

        while (i < content.length) {
            val ch = content[i]

            if (!inCodeSpan && (ch == '`' || ch == '~')) {
                val lineStart = sb.lastIndexOf('\n') + 1
                val atLineStart = sb.length == lineStart || sb.substring(lineStart).isBlank()
                if (atLineStart) {
                    var run = 0
                    while (i + run < content.length && content[i + run] == ch) run++
                    if (run >= 3) {
                        inFence = !inFence
                        sb.append(content, i, i + run)
                        i += run
                        continue
                    }
                }
            }

            if (!inFence && ch == '`') {
                inCodeSpan = !inCodeSpan
                sb.append(ch)
                i++
                continue
            }

            if (!inFence && !inCodeSpan && ch == '@') {
                when {
                    content.startsWith("everyone", i + 1) &&
                            (i + 9 >= content.length || !content[i + 9].isLetterOrDigit()) -> {
                        sb.append("<@EVERYONE>")
                        i += 9
                        continue
                    }

                    content.startsWith("online", i + 1) &&
                            (i + 7 >= content.length || !content[i + 7].isLetterOrDigit()) -> {
                        sb.append("<@ONLINE>")
                        i += 7
                        continue
                    }
                }
            }

            sb.append(ch)
            i++
        }

        return sb.toString()
    }

    /**
     * Puts the draft content in the KV storage, the in-memory state of the message content,
     * and, if [setInitial] is true, updates the text field to say the new [content].
     */
    /** What was in the message box, which isn't always what was sent: a character's prefix, for example, is taken off. */
    private class Unsent(val written: String, val files: List<FileArgs>, val replies: List<SendMessageReply>)

    /** Messages that couldn't be sent, by their nonce. */
    private val unsent = mutableMapOf<String, Unsent>()

    /** What goes back into the message box of a channel that wasn't open when sending failed. */
    private val returned = mutableMapOf<String, Unsent>()

    /** Adds a file to the message in [target], even if another channel was opened while it was being prepared. */
    fun addAttachment(target: String, file: FileArgs) {
        if (channelId == target) {
            // The same one twice has no use
            if (file.file !in draftAttachments.map { it.file }) draftAttachments.add(file)
        } else {
            val waiting = returned[target]
            returned[target] = Unsent(waiting?.written.orEmpty(), waiting?.files.orEmpty() + file, waiting?.replies.orEmpty())
        }
    }

    /** Breaks off the upload in this channel, and has the server delete what it has of it. */
    fun cancelUpload() {
        uploads[channelId]?.job?.cancel()
    }

    /** Puts a message that couldn't be sent back into the message box, together with what's there already. */
    fun takeBack(failed: ChannelScreenItem.FailedMessage) {
        if (editingMessage != null) return
        updateItems(failed.message.channel) { current -> current.filter { it !== failed } }
        val message = unsent.remove(failed.message.nonce) ?: return
        putDraftContent(listOf(message.written, draftContent).filter { it.isNotBlank() }.joinToString("\n"), true)
        draftAttachments.addAll(message.files)
        draftReplyTo.addAll(message.replies.filter { reply -> draftReplyTo.none { it.id == reply.id } })
    }

    fun putDraftContent(content: String, setInitial: Boolean = false) {
        viewModelScope.launch {
            kvStorage.set("draftContent/${channel?.id}", content)
        }

        if (editingMessage == null) {
            if (content.isNotBlank()) {
                startTyping()
                stopTypingJob?.cancel()
                queueStopTyping()
            } else {
                stopTypingJob?.cancel()
                stopTyping()
            }
        }

        draftContent = content
        if (setInitial) {
            initialTextFieldValue = content
            initialTextFieldValueDirtyMarker = ULID.makeNext()
        }
    }

    suspend fun addReplyTo(messageId: String) {
        if (draftReplyTo.size >= 5) return
        if (draftReplyTo.any { it.id == messageId }) return

        val shouldMention = kvStorage.getBoolean("mentionOnReply") ?: false
        draftReplyTo.add(SendMessageReply(messageId, shouldMention))
    }

    suspend fun toggleMentionOnReply(messageId: String) {
        val shouldMention = draftReplyTo.find { it.id == messageId }?.mention ?: false
        val newItems = draftReplyTo.map {
            if (it.id == messageId) {
                it.copy(mention = !shouldMention)
            } else {
                it
            }
        }
        draftReplyTo.clear()
        draftReplyTo.addAll(newItems)
        kvStorage.set("mentionOnReply", !shouldMention)
    }

    fun updatePickerTab(tab: ComposerPickerTab) {
        pickerTab = tab
        viewModelScope.launch {
            kvStorage.set(PICKER_TAB_KEY, tab.name)
        }
    }

    fun updateSaveKeyboardHeight(height: Int) {
        viewModelScope.launch {
            kvStorage.set("keyboardHeight", height)
        }
        keyboardHeight = height
    }

    private suspend fun applyMessageEdit() {
        try {
            editMessage(
                channelId = channel?.id ?: return,
                messageId = editingMessage ?: return,
                newContent = draftContent,
            )
            putDraftContent("", true)
        } catch (e: Exception) {
            Logger.withTag("ChannelScreenViewModel").e("Failed to edit message", e)
        }
    }

    fun sendPendingMessage() {
        if (editingMessage == null && draftContent.isBlank() && draftAttachments.isEmpty()) return
        sendMessageInternal(contentOverride = null, attachmentsOverride = null)
    }

    /**
     * Sends [attachment] with [content] without touching the draft attachments.
     */
    fun sendAttachmentMessage(content: String, attachment: FileArgs): Boolean {
        if (isSending || editingMessage != null) return false
        sendMessageInternal(contentOverride = content, attachmentsOverride = listOf(attachment))
        return true
    }

    /** Sends a sticker on its own, leaving the typed draft and its files untouched. */
    fun sendSticker(sticker: FileArgs): Boolean {
        if (isSending || editingMessage != null) return false
        sendMessageInternal(
            contentOverride = "",
            attachmentsOverride = listOf(sticker),
            keepDraftContent = true,
        )
        return true
    }

    /**
     * Sends a Gifbox GIF as a link, leaving the typed draft untouched.
     */
    fun sendGif(gif: GifboxGif): Boolean {
        if (isSending || editingMessage != null) return false
        sendMessageInternal(
            contentOverride = gif.url,
            attachmentsOverride = emptyList(),
            keepDraftContent = true,
        )
        if (gif.id.isEmpty()) return true
        viewModelScope.launch {
            try {
                GifboxApi.share(gif.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("ChannelScreenViewModel").w { "Failed to register Gifbox share: " + e.stackTraceToString() }
            }
        }
        return true
    }

    private fun sendMessageInternal(
        contentOverride: String?,
        attachmentsOverride: List<FileArgs>?,
        keepDraftContent: Boolean = false,
    ) {
        if (isSending) return

        val target = channelId ?: return
        if (editingMessage != null) {
            viewModelScope.launch {
                sending[target] = Unit
                try {
                    applyMessageEdit()
                    editingMessage = null
                } finally {
                    sending.remove(target)
                }
            }
            return
        }

        // Immediately, make copies of the draft content and replyTo list, as
        // 1. they will be cleared
        // 2. if the user changes the content while the message is being sent we want to persist
        //    the original content
        val written = contentOverride ?: draftContent
        val spoken = characters.takeIf { canUseCharacters && contentOverride == null }?.speakerOf(written)
        val content = contentOverride
            ?: MessageProcessor.processOutgoing(spoken?.second ?: written, channel?.server)
        val masquerade = (spoken?.first ?: speaker)?.let { Masquerade(name = it.name, avatar = it.avatar) }
        val replyTo = draftReplyTo.toList()
        val returnToLatestBeforeRenderingSend = canLoadNewer

        val files = attachmentsOverride ?: draftAttachments.toList()

        // First we upload (the next 5) attachments...
        sending[target] = Unit
        viewModelScope.launch {
            if (returnToLatestBeforeRenderingSend) {
                loadMessagesJob?.cancel()
                requestSequence++
                isJumpLoading = false
                isLoadingOlder = false
                isLoadingNewer = false
                try {
                    replaceWithLatest(
                        markLastAsRead = true,
                        requestScrollToBottom = true,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.withTag("ChannelScreenViewModel").e { "Failed to return to latest before sending: " + e.stackTraceToString() }
                }
            }

            val takenAttachments = if (attachmentsOverride == null && files.isNotEmpty()) {
                files.take(maxAttachmentsPerMessage())
            } else {
                files
            }
            val message = Unsent(written, takenAttachments, replyTo)
            val attachmentIds = arrayListOf<String>()
            val upload = Upload(coroutineContext[Job], message.takeIf { attachmentsOverride == null })
            if (takenAttachments.isNotEmpty()) uploads[target] = upload

            takenAttachments.forEachIndexed { index, it ->
                try {
                    val id = uploadAttachment(
                        file = it.file,
                        name = if (it.spoiler) "SPOILER_${it.filename}" else it.filename,
                        contentType = it.contentType,
                        onProgress = { current, total ->
                            upload.progress = (index + current.toFloat() / total) / takenAttachments.size
                        }
                    )
                    attachmentIds.add(id)
                } catch (e: Exception) {
                    discardUploads(attachmentIds)
                    if (e is CancellationException) throw e
                    Logger.withTag("ChannelScreenViewModel").e("Failed to upload attachment", e)
                    // Here it's still in the message box
                    if (channelId != target && attachmentsOverride == null) returned[target] = message
                    uploadError = uploadErrorMessage(e, it.filename)
                    return@launch
                }
            }
            // From here on it can't be taken back
            ensureActive()
            uploads.remove(target)

            val nonce = ULID.makeNext()
            val prospectiveMessage = Message(
                id = nonce,
                channel = target,
                author = StoatAPI.selfId,
                content = content,
                nonce = nonce,
                masquerade = masquerade,
                attachments = listOf(),
                replies = listOf(),
                tail = items.firstOrNull()?.takeIf { channelId == target }?.let {
                    val last = when (it) {
                        is ChannelScreenItem.RegularMessage -> it.message
                        is ChannelScreenItem.ProspectiveMessage -> it.message
                        else -> null
                    }
                    last?.author == StoatAPI.selfId && last?.masquerade == masquerade
                } ?: false
            )

            val ast = parseAst(content)
            updateItems(prospectiveMessage.channel) { current ->
                listOf(ChannelScreenItem.ProspectiveMessage(prospectiveMessage, ast)) + current
            }

            val isOpen = channelId == target
            if (!keepDraftContent) {
                kvStorage.remove("draftContent/$target")
                if (isOpen) putDraftContent("", true)
            }
            if (isOpen) {
                draftReplyTo.clear()
                if (attachmentsOverride == null) draftAttachments.removeAll(takenAttachments)
            }

            try {
                sendMessage(
                    channelId = target,
                    content = content,
                    nonce = nonce,
                    replies = replyTo,
                    attachments = attachmentIds,
                    idempotencyKey = ULID.makeNext(),
                    masquerade = masquerade
                )
            } catch (e: Exception) {
                Logger.withTag("ChannelScreenViewModel").e("Failed to send message", e)
                discardUploads(attachmentIds)
                if (channelId == target) {
                    unsent[nonce] = message
                } else {
                    returned[target] = message
                    if (!keepDraftContent) kvStorage.set("draftContent/$target", written)
                }
                updateItems(prospectiveMessage.channel) { current ->
                    listOf(
                        ChannelScreenItem.FailedMessage(
                            prospectiveMessage,
                            ast
                        )
                    ) + current.filter { it !is ChannelScreenItem.ProspectiveMessage }
                }
            }
        }.invokeOnCompletion {
            uploads.remove(target)
            sending.remove(target)
        }
    }

    /** These aren't part of a message after all. */
    private fun discardUploads(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { ids.forEach { discardUpload(it, "attachments") } }
    }


    private suspend fun fetchMessagePage(
        channelId: String,
        amount: Int,
        before: String? = null,
        after: String? = null,
        nearby: String? = null,
        sort: String? = null,
    ): List<Message> {
        val response = fetchMessagesFromChannel(
            channelId = channelId,
            limit = amount,
            includeUsers = true,
            before = before,
            after = after,
            nearby = nearby,
            sort = sort,
        )

        response.users.orEmpty().forEach { user ->
            user.id?.let { StoatAPI.userCache.getOrPut(it) { user } }
        }
        response.members.orEmpty().forEach { member ->
            member.id?.let { id ->
                if (!StoatAPI.members.hasMember(id.server, id.user)) {
                    StoatAPI.members.setMember(id.server, member)
                }
            }
        }

        val messages = normalizeByUlid(response.messages.orEmpty()) { it.id }
        messages.forEach { message ->
            message.author?.let { addUserIfUnknown(it) }
            message.id?.let { StoatAPI.messageCache[it] = message }
        }
        resolveMentionedUsers(messages)
        return messages
    }

    private suspend fun messagesToItems(messages: Iterable<Message>): List<ChannelScreenItem> =
        messages.map { message ->
            if (message.system != null) {
                ChannelScreenItem.SystemMessage(message)
            } else {
                ChannelScreenItem.RegularMessage(message, parseAst(message.content))
            }
        }

    private fun loadedMessageIds(): List<String> = items.mapNotNull { it.messageIdOrNull() }

    private suspend fun replaceWithLatest(
        amount: Int = 50,
        markLastAsRead: Boolean,
        requestScrollToBottom: Boolean,
    ) {
        val expectedChannelId = channelId ?: return
        val messages = fetchMessagePage(expectedChannelId, amount)
        val latest = messagesToItems(messages)
        if (channelId != expectedChannelId) return

        updateItems(expectedChannelId) { latest }
        canLoadNewer = false
        canLoadOlder = messages.size >= amount
        hasUnseenNewMessages = false
        didInitialChannelFetch = true
        isInitialLoading = false

        newMessages.canLoadOlder = canLoadOlder

        // Otherwise [markSeen] does it once someone is back
        if (markLastAsRead && isLookedAt) {
            val latestMessageId = messages.firstOrNull()?.id
            if (latestMessageId != null) {
                runCatching { ackMessage(latestMessageId) }
            } else {
                StoatAPI.unreads.clearMentions(expectedChannelId)
            }
        }
        if (requestScrollToBottom) {
            scrollRequest = ChannelScrollRequest.Bottom(++requestSequence)
        }
    }

    fun loadLatest(
        amount: Int = 50,
        markLastAsRead: Boolean = true,
        requestScrollToBottom: Boolean = false,
    ) {
        loadMessagesJob?.cancel()
        requestSequence++
        isJumpLoading = false
        isLoadingOlder = false
        isLoadingNewer = false
        jumpFailure = null
        isInitialLoading = !didInitialChannelFetch
        loadMessagesJob = viewModelScope.launch {
            try {
                replaceWithLatest(amount, markLastAsRead, requestScrollToBottom)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isInitialLoading = false
                Logger.withTag("ChannelScreenViewModel").e { "Failed to fetch latest messages: " + e.stackTraceToString() }
            }
        }
    }

    fun loadOlder(amount: Int = 50) {
        if (!canLoadOlder || isLoadingOlder || isLoadingNewer || isJumpLoading) return
        val expectedChannelId = channelId ?: return
        val oldestId = loadedMessageIds().minOrNull() ?: return

        isLoadingOlder = true
        loadMessagesJob = viewModelScope.launch {
            try {
                val messages = fetchMessagePage(
                    channelId = expectedChannelId,
                    amount = amount,
                    before = oldestId,
                )
                val older = messagesToItems(messages)
                if (channelId != expectedChannelId) return@launch

                updateItems(expectedChannelId) { current -> current + older }
                canLoadOlder = messages.size >= amount
                newMessages.canLoadOlder = canLoadOlder
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("ChannelScreenViewModel").e { "Failed to fetch older messages: " + e.stackTraceToString() }
            } finally {
                isLoadingOlder = false
            }
        }
    }

    fun loadNewer(amount: Int = 50) {
        if (!canLoadNewer || isLoadingOlder || isLoadingNewer || isJumpLoading) return
        val expectedChannelId = channelId ?: return
        val newestId = loadedMessageIds().maxOrNull() ?: return

        isLoadingNewer = true
        loadMessagesJob = viewModelScope.launch {
            try {
                val messages = fetchMessagePage(
                    channelId = expectedChannelId,
                    amount = amount,
                    after = newestId,
                    sort = "Oldest",
                )
                val newer = messagesToItems(messages)
                if (channelId != expectedChannelId) return@launch

                updateItems(expectedChannelId) { current -> current + newer }
                canLoadNewer = messages.size >= amount
                if (!canLoadNewer) {
                    hasUnseenNewMessages = false
                    if (isLookedAt) loadedMessageIds().maxOrNull()?.let { runCatching { ackMessage(it) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("ChannelScreenViewModel").e { "Failed to fetch newer messages: " + e.stackTraceToString() }
            } finally {
                isLoadingNewer = false
            }
        }
    }

    fun requestJump(messageId: String, amount: Int = 50) {
        if (loadedMessageIds().contains(messageId)) {
            loadMessagesJob?.cancel()
            isJumpLoading = false
            isLoadingOlder = false
            isLoadingNewer = false
            jumpFailure = null
            scrollRequest =
                ChannelScrollRequest.FocusMessage(
                    messageId = messageId,
                    animated = true,
                    requestId = ++requestSequence,
                )
            return
        }

        val expectedChannelId = channelId ?: return
        loadMessagesJob?.cancel()
        isLoadingOlder = false
        isLoadingNewer = false
        isJumpLoading = true
        jumpFailure = null
        val requestId = ++requestSequence

        loadMessagesJob = viewModelScope.launch {
            try {
                val messages = fetchMessagePage(
                    channelId = expectedChannelId,
                    amount = amount,
                    nearby = messageId,
                )
                if (channelId != expectedChannelId || requestId != requestSequence) return@launch
                if (messages.none { it.id == messageId }) {
                    jumpFailure = MessageJumpFailure(messageId, requestId)
                    return@launch
                }

                val boundaries = calculateNearbyBoundaries(
                    messageIds = messages.mapNotNull { it.id },
                    targetMessageId = messageId,
                    requestedLimit = amount,
                )
                val nearby = messagesToItems(messages)
                if (channelId != expectedChannelId || requestId != requestSequence) return@launch
                updateItems(expectedChannelId) { nearby }
                canLoadNewer = boundaries.canLoadNewer
                canLoadOlder = boundaries.canLoadOlder
                newMessages.canLoadOlder = canLoadOlder
                hasUnseenNewMessages = false
                didInitialChannelFetch = true
                scrollRequest = ChannelScrollRequest.FocusMessage(
                    messageId = messageId,
                    animated = false,
                    requestId = requestId,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (channelId == expectedChannelId && requestId == requestSequence) {
                    jumpFailure = MessageJumpFailure(messageId, requestId)
                }
                Logger.withTag("ChannelScreenViewModel").e { "Failed to jump to message: " + e.stackTraceToString() }
            } finally {
                if (requestId == requestSequence) {
                    isJumpLoading = false
                }
            }
        }
    }

    fun jumpToNewMessages() {
        val first = newMessages.firstId
        newMessages.isBannerDone = true
        if (first != null) return requestJump(first)

        // They go back further than what is loaded
        val expectedChannelId = channelId ?: return
        val readUpTo = newMessages.readUpTo ?: return
        viewModelScope.launch {
            try {
                val id = fetchMessagePage(expectedChannelId, amount = 1, after = readUpTo, sort = "Oldest").firstOrNull()?.id
                if (id != null && channelId == expectedChannelId) requestJump(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                newMessages.isBannerDone = false
                Logger.withTag("ChannelScreenViewModel").w(e) { "Failed to find the first new message" }
            }
        }
    }

    fun consumeScrollRequest(requestId: Long) {
        if (scrollRequest?.requestId == requestId) scrollRequest = null
    }

    fun consumeJumpFailure(requestId: Long) {
        if (jumpFailure?.requestId == requestId) jumpFailure = null
    }

    /** Someone came back to this chat, so what arrived in the meantime is read now. */
    fun markSeen(seenChannelId: String) {
        if (channelId != seenChannelId || !didInitialChannelFetch) return
        val newest = loadedMessageIds().maxOrNull() ?: return
        if (!StoatAPI.unreads.hasUnread(seenChannelId, newest, channel?.server)) return
        viewModelScope.launch {
            try {
                ackMessage(newest)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("ChannelScreenViewModel").w(e) { "Failed to mark the chat as read" }
            }
        }
    }

    suspend fun ackMessage(messageId: String) {
        StoatAPI.unreads.markAsRead(channel?.id ?: return, messageId, sync = true)
    }

    private fun resolveMentionedUsers(messages: Iterable<Message>) {
        val serverId = channel?.server
        val missing = messages.flatMap { it.mentions.orEmpty() }
            .distinct()
            .filter { id ->
                "$serverId:$id" !in mentionLookups && (
                    StoatAPI.userCache[id] == null ||
                        (serverId != null && !StoatAPI.members.hasMember(serverId, id))
                    )
            }
        if (missing.isEmpty()) return
        mentionLookups += missing.map { "$serverId:$it" }

        // Mentions only read from the caches, so fetch whoever isn't there yet or they show as IDs
        viewModelScope.launch {
            missing.chunked(10).forEach { batch ->
                batch.map { id ->
                    async {
                        try {
                            addUserIfUnknown(id)
                            if (serverId != null && !StoatAPI.members.hasMember(serverId, id)) {
                                // Getting rate limited gives us an empty member, not an error
                                checkNotNull(fetchMember(serverId, id).id) { "Got a member without an ID" }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // NotFound just means they're not in the server, anything else is worth another try later
                            if (e.message != "NotFound") mentionLookups -= "$serverId:$id"
                            Logger.withTag("ChannelScreenViewModel").w(e) { "Failed to fetch mentioned user $id" }
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private fun hydrateIncomingMessage(message: MessageFrame, expectedChannelId: String) {
        resolveMentionedUsers(listOf(message))
        val userId = message.author
        val serverId = channel?.server

        if (userId != null) {
            viewModelScope.launch {
                try {
                    addUserIfUnknown(userId)
                    if (serverId != null && !StoatAPI.members.hasMember(serverId, userId)) {
                        fetchMember(serverId, userId)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.withTag("ChannelScreenViewModel").e {
                        "Failed to hydrate message author:\n${e.stackTraceToString()}"
                    }
                }
            }
        }

        val messageId = message.id
        if (
            messageId != null &&
            (message.author == StoatAPI.selfId || StoatAPI.unreads.isActiveChannel(expectedChannelId))
        ) {
            viewModelScope.launch {
                try {
                    StoatAPI.unreads.markAsRead(expectedChannelId, messageId, sync = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.withTag("ChannelScreenViewModel").e { "Failed to ack message:\n${e.stackTraceToString()}" }
                }
            }
        }

        if (messageId != null && message.system == null && !message.content.isNullOrBlank()) {
            viewModelScope.launch {
                val ast = try {
                    withContext(Dispatchers.Default) { parseAst(message.content) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.withTag("ChannelScreenViewModel").e {
                        "Failed to parse incoming message:\n${e.stackTraceToString()}"
                    }
                    return@launch
                }
                if (channelId != expectedChannelId) return@launch

                val index = items.indexOfFirst { item ->
                    item is ChannelScreenItem.RegularMessage && item.message.id == messageId
                }
                val current = items.getOrNull(index) as? ChannelScreenItem.RegularMessage
                    ?: return@launch
                if (current.message.content == message.content) {
                    items[index] = current.copy(mdAst = ast)
                }
            }
        }
    }

    private suspend fun listenToWsEvents() {
        StoatAPI.wsFrameChannel.onEach {
            try {
                when (it) {
                    is MessageFrame -> {
                        if (it.channel != channel?.id) return@onEach
                        it.author?.let(::clearTypingUser)

                        // If we already have the message we are just catching up on the WebSocket connection. Skip
                        if (items.any { m -> (m is ChannelScreenItem.RegularMessage && m.message.id == it.id) || (m is ChannelScreenItem.SystemMessage && m.message.id == it.id) }) return@onEach
                        it.id?.let { messageId -> StoatAPI.messageCache[messageId] = it }

                        if (canLoadNewer) {
                            hasUnseenNewMessages = true
                            return@onEach
                        }

                        if (it.author == StoatAPI.selfId) {
                            newMessages.clear()
                        } else if (!isLookedAt) {
                            newMessages.arrivedUnseen()
                        }

                        if (didInitialChannelFetch) { // this check is so that we don't end up with a message that arrives at the same time as the initial fetch in front of the loading indicator
                            val newItem = when {
                                it.system != null -> ChannelScreenItem.SystemMessage(it)
                                else -> ChannelScreenItem.RegularMessage(it, null)
                            }
                            updateItems(it.channel) { current ->
                                listOf(newItem) + current.filter { m ->
                                    if (m is ChannelScreenItem.ProspectiveMessage) {
                                        m.message.id != it.nonce
                                    } else {
                                        true
                                    }
                                }
                            }
                        }

                        hydrateIncomingMessage(it, channel?.id ?: return@onEach)
                    }

                    is MessageDeleteFrame -> {
                        if (it.channel != channel?.id) return@onEach

                        updateItems(it.channel) { current ->
                            current.filter { m ->
                                if (m is ChannelScreenItem.RegularMessage) {
                                    m.message.id != it.id
                                } else {
                                    true
                                }
                            }
                        }
                    }


                    is MessageUpdateFrame -> {
                        if (it.channel != channel?.id) return@onEach

                        val messageFrame =
                            StoatJson.decodeFromJsonElement(MessageFrame.serializer(), it.data)

                        val currentMessage = items.find { m ->
                            m is ChannelScreenItem.RegularMessage && m.message.id == it.id
                        } as? ChannelScreenItem.RegularMessage ?: return@onEach

                        if (messageFrame.author != null) {
                            addUserIfUnknown(messageFrame.author!!)
                        }
                        resolveMentionedUsers(listOf(currentMessage.message.mergeWithPartial(messageFrame)))
                        val updatedAst = if (messageFrame.content != null) {
                            parseAst(currentMessage.message.mergeWithPartial(messageFrame).content)
                        } else {
                            null
                        }

                        updateItems(it.channel) { current ->
                            current.map { m ->
                                if (m is ChannelScreenItem.RegularMessage && m.message.id == it.id) {
                                    ChannelScreenItem.RegularMessage(
                                        m.message.mergeWithPartial(messageFrame).clearFields(it.clear),
                                        if (messageFrame.content != null) updatedAst else m.mdAst,
                                    )
                                } else {
                                    m
                                }
                            }
                        }
                    }

                    is MessageAppendFrame -> {
                        if (it.channel != channel?.id) return@onEach

                        val hasMessage = items.any { currentMsg ->
                            currentMsg is ChannelScreenItem.RegularMessage && currentMsg.message.id == it.id
                        }

                        if (!hasMessage) return@onEach

                        updateItems(it.channel) { current ->
                            current.map { currentMsg ->
                                if (currentMsg is ChannelScreenItem.RegularMessage && currentMsg.message.id == it.id) {
                                    StoatAPI.messageCache[it.id]?.let { m ->
                                        ChannelScreenItem.RegularMessage(m, currentMsg.mdAst)
                                    } ?: return@map currentMsg
                                } else {
                                    currentMsg
                                }
                            }
                        }
                    }

                    is MessageReactFrame -> {
                        if (it.channel_id != channel?.id) return@onEach

                        val hasMessage = items
                            .filterIsInstance<ChannelScreenItem.RegularMessage>()
                            .any { msg ->
                                msg.message.id == it.id
                            }

                        if (!hasMessage) return@onEach

                        updateItems(it.channel_id) { current ->
                            current.map { currentMsg ->
                                if (currentMsg is ChannelScreenItem.RegularMessage && currentMsg.message.id == it.id) {
                                    StoatAPI.messageCache[it.id]?.let { m ->
                                        ChannelScreenItem.RegularMessage(m, currentMsg.mdAst)
                                    } ?: return@map currentMsg
                                } else {
                                    currentMsg
                                }
                            }
                        }
                    }

                    is MessageUnreactFrame -> {
                        if (it.channel_id != channel?.id) return@onEach

                        val hasMessage = items
                            .filterIsInstance<ChannelScreenItem.RegularMessage>()
                            .any { msg ->
                                msg.message.id == it.id
                            }

                        if (!hasMessage) return@onEach

                        updateItems(it.channel_id) { current ->
                            current.map { currentMsg ->
                                if (currentMsg is ChannelScreenItem.RegularMessage && currentMsg.message.id == it.id) {
                                    StoatAPI.messageCache[it.id]?.let { m ->
                                        ChannelScreenItem.RegularMessage(m, currentMsg.mdAst)
                                    } ?: return@map currentMsg
                                } else {
                                    currentMsg
                                }
                            }
                        }
                    }

                    is ChannelStartTypingFrame -> {
                        if (it.id != channel?.id) return@onEach
                        if (it.user == StoatAPI.selfId) return@onEach

                        refreshTypingUser(it.user)
                        viewModelScope.launch {
                            try {
                                addUserIfUnknown(it.user)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Logger.withTag("ChannelScreenViewModel").e {
                                    "Failed to hydrate typing user:\n${e.stackTraceToString()}"
                                }
                            }
                        }
                    }

                    is ChannelStopTypingFrame -> {
                        if (it.id != channel?.id) return@onEach

                        clearTypingUser(it.user)
                    }

                    is ChannelDeleteFrame -> {
                        if (it.id != channelId) return@onEach
                        // FIXME This is UI logic from the view model. Too bad!
                        val destination = channelServerId
                            ?.let { server -> ChatRouterDestination.NoCurrentChannel(server) }
                            ?: ChatRouterDestination.Friends
                        ActionChannel.send(Action.ChatNavigate(destination))
                    }

                    is RealtimeSocketFrames.Reconnected -> {
                        Logger.withTag("ChannelScreen").d("Reconnected to WS.")
                        if (canLoadNewer) {
                            hasUnseenNewMessages = true
                        } else {
                            loadLatest(markLastAsRead = true)
                        }
                        clearAllTypingUsers()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("ChannelScreenViewModel").e { "Failed to receive WS frame:\n${e.stackTraceToString()}" }
            }
        }.collect()
    }

    suspend fun listenToUiCallbacks() {
        withContext(Dispatchers.Main) {
            UiCallbacks.uiCallbackFlow.onEach {
                Logger.withTag("ChannelScreen").d("Received UI callback: $it")

                when (it) {
                    is UiCallback.ReplyToMessage -> {
                        val message = items.find { m ->
                            m is ChannelScreenItem.RegularMessage && m.message.id == it.messageId
                        } as? ChannelScreenItem.RegularMessage ?: return@onEach

                        val shouldMention = kvStorage.getBoolean("mentionOnReply") ?: false
                        draftReplyTo.add(
                            SendMessageReply(
                                message.message.id ?: return@onEach,
                                shouldMention
                            )
                        )
                    }

                    is UiCallback.EditMessage -> {
                        editingMessage = it.messageId
                        val message = items.find { m ->
                            m is ChannelScreenItem.RegularMessage && m.message.id == it.messageId
                        } as? ChannelScreenItem.RegularMessage ?: return@onEach

                        putDraftContent(message.message.content ?: "", true)
                        this@ChannelScreenViewModel.draftAttachments.clear()
                        draftReplyTo.clear()
                    }

                    is UiCallback.ReplyToMessageWithContent -> {
                        val message = items.find { m ->
                            m is ChannelScreenItem.RegularMessage && m.message.id == it.messageId
                        } as? ChannelScreenItem.RegularMessage ?: return@onEach

                        val shouldMention = kvStorage.getBoolean("mentionOnReply") ?: false
                        draftReplyTo.add(
                            SendMessageReply(
                                message.message.id ?: return@onEach,
                                shouldMention
                            )
                        )
                        putDraftContent(it.content, true)
                    }
                }
            }.catch {
                Logger.withTag("ChannelScreen").e("Failed to receive UI callback", it)
            }.launchIn(this)
        }
    }

    /**
     * Applies [transform] to the current items and regroups them in one synchronous step, so nothing
     * can change the list between reading and writing it. Slow work (parsing, fetching) must happen
     * before calling this. Does nothing if the channel is no longer [expectedChannelId], so late
     * results can never leak into another channel.
     */
    private fun updateItems(
        expectedChannelId: String?,
        transform: (List<ChannelScreenItem>) -> List<ChannelScreenItem>,
    ) {
        if (expectedChannelId == null || expectedChannelId != channelId) return
        val newItems = transform(items.toList())
        // Spec https://wiki.rvlt.gg/index.php/Text_Channel_(UI)#Message_Grouping_Algorithm
        val innerItems = normalizeByUlid(newItems) { it.messageIdOrNull() }.toMutableStateList()
        // Let L be the list of messages ordered from newest to oldest
        val allItemsThatAreMessages =
            innerItems.filterIsInstance<ChannelScreenItem.RegularMessage>()
        // Let E be the list of elements to be rendered
        val allItems = innerItems

        val groupedItems = mutableListOf<ChannelScreenItem>()

        // For each message M in L:
        allItems.forEachIndexed { index, m ->
            // [Deviation from spec: if M is not a [Regular/System]Message we just put it in the list...]
            if (m !is ChannelScreenItem.RegularMessage && m !is ChannelScreenItem.SystemMessage) {
                groupedItems.add(m)
                Logger.withTag("ChannelScreenViewModel").d("Non-regular message: $m. Skipping grouping.")
                return@forEachIndexed
            }

            val message = when (m) {
                is ChannelScreenItem.RegularMessage -> m.message
                is ChannelScreenItem.SystemMessage -> m.message
                else -> null
            }

            // Let tail be true
            var tail = true
            // Let date be null
            var date: Instant? = null
            // Let next be the next item in list L
            val next = allItems.getOrNull(index + 1)
            // If next is not null:
            if (next != null) {
                // Let adate and bdate be the times the message M and the next message were created respectively
                val adate = message?.id?.let { ULID.asTimestamp(it) }?.let {
                    Instant.fromEpochMilliseconds(it)
                }
                val bdate = (next as? ChannelScreenItem.RegularMessage)?.message?.id?.let {
                    ULID.asTimestamp(it)
                }?.let {
                    Instant.fromEpochMilliseconds(it)
                }

                // [Deviation from spec: if either adate or bdate is null but next is a RegularMessage we skip this message]
                if ((adate == null || bdate == null) && next is ChannelScreenItem.RegularMessage) {
                    return@forEachIndexed
                }

                if (adate != null && bdate != null) {
                    // If adate and bdate are not the same day:
                    val zone = TimeZone.currentSystemDefault()
                    val adateLocal = adate.toLocalDateTime(zone).date
                    val bdateLocal = bdate.toLocalDateTime(zone).date
                    if (adateLocal != bdateLocal) {
                        // Let date be adate
                        date = adate
                    }
                }

                val minuteDifference = adate?.let {
                    bdate?.let { bdate -> it.minus(bdate) }
                }?.inWholeMinutes

                // [Conditions, which we have extracted into variables for readability]
                // Message M and last [spec should say next] have the same author
                val authorsMatch =
                    message?.author == (next as? ChannelScreenItem.RegularMessage)?.message?.author
                // The difference between bdate and adate is equal to or over 7 minutes
                val closeEnough = minuteDifference != null && minuteDifference >= 7
                // The masquerades for message M and last [spec should say next] do not match
                val masqueradesMatch =
                    message?.masquerade == (next as? ChannelScreenItem.RegularMessage)?.message?.masquerade
                // [Possible optimisation: in theory we should not need to check for system messages here as they are a separate type of renderable item]
                // The message M or last [spec should say next] is a system message
                val eitherIsSystem =
                    message?.system != null || (next as? ChannelScreenItem.RegularMessage)?.message?.system != null
                // Message M replies to one or more messages
                val messageHasReplies = message?.replies?.isNotEmpty() == true

                // Let tail be false if one of the following conditions is satisfied:
                if (!authorsMatch || closeEnough || !masqueradesMatch || eitherIsSystem || messageHasReplies) {
                    tail = false
                }
            }
            // Else if next is null:
            else {
                // Let tail be false
                tail = false
            }

            // Push the message
            groupedItems.add(
                when (m) {
                    is ChannelScreenItem.RegularMessage -> ChannelScreenItem.RegularMessage(
                        m.message.copy(tail = tail), m.mdAst
                    )

                    is ChannelScreenItem.ProspectiveMessage -> ChannelScreenItem.ProspectiveMessage(
                        m.message.copy(tail = tail), m.mdAst
                    )

                    is ChannelScreenItem.SystemMessage -> ChannelScreenItem.SystemMessage(
                        m.message.copy(tail = tail)
                    )

                    else -> m
                }
            )
            // [Deviation from spec: we first push the message, then the date, to preserve UI order]
            // If date is not null:
            if (date != null) {
                // Push the date
                groupedItems.add(ChannelScreenItem.DateDivider(date))
            }
        }

        items.clear()
        items.addAll(groupedItems.fastDistinctBy {
            when (it) {
                is ChannelScreenItem.RegularMessage -> it.message.id
                is ChannelScreenItem.SystemMessage -> it.message.id
                is ChannelScreenItem.DateDivider -> it.instant.toString()
                else -> it.toString() // Fallback for other item types
            }
        })
    }

    var showPhysicalKeyboardSpark by mutableStateOf(false)
    fun usesPhysicalKeyboard() {
        viewModelScope.launch {
            if (kvStorage.getBoolean("spark/physicalKeyboard/dismissed") != true) {
                showPhysicalKeyboardSpark = true
            }
        }
    }

    fun dismissPhysicalKeyboardSpark() {
        viewModelScope.launch {
            kvStorage.set("spark/physicalKeyboard/dismissed", true)
            showPhysicalKeyboardSpark = false
        }
    }
}
