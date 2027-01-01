package chat.stoat.screens.chat

import chat.stoat.api.routes.custom.isSticker
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.result.LocalResultEventBus
import chat.stoat.api.StoatAPI
import chat.stoat.api.internals.ULID
import chat.stoat.api.realtime.frames.receivable.MessageDeleteFrame
import chat.stoat.api.routes.channel.fetchMessagesFromChannel
import chat.stoat.composables.chat.MessageAttachment
import chat.stoat.composables.chat.authorName
import chat.stoat.composables.chat.formatLongAsTime
import chat.stoat.composables.chat.rememberFileOpener
import chat.stoat.composables.generic.ScrollingColumn
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.model.data.STOAT_FILES
import chat.stoat.core.model.schemas.AutumnResource
import chat.stoat.core.model.schemas.Message
import chat.stoat.internals.Platform
import chat.stoat.internals.extensions.zero
import chat.stoat.navigation.Navigator
import chat.stoat.navigation.Route
import chat.stoat.platform.LocalToaster
import chat.stoat.platform.show
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.back
import chat.stoat.shared.resources.channel_files
import chat.stoat.shared.resources.channel_files_all
import chat.stoat.shared.resources.channel_files_copied
import chat.stoat.shared.resources.channel_files_copy_link
import chat.stoat.shared.resources.channel_files_empty
import chat.stoat.shared.resources.channel_files_error
import chat.stoat.shared.resources.channel_files_go_to_message
import chat.stoat.shared.resources.channel_files_media
import chat.stoat.shared.resources.channel_files_more
import chat.stoat.shared.resources.channel_files_other
import chat.stoat.shared.resources.tap_to_retry
import co.touchlab.kermit.Logger
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Messages the server sends at a time */
private const val PAGE = 100

/** Pages to look through before waiting to be asked for more */
private const val MAX_PAGES = 5

/** Stop looking once this many more messages with files were found */
private const val ENOUGH = 20

enum class FileKind { All, Media, Other }

private val AutumnResource.isMedia get() = metadata?.type == "Image" || metadata?.type == "Video"

private fun linkTo(file: AutumnResource) =
    "$STOAT_FILES/attachments/${file.id}/${(file.filename ?: "file").encodeURLPathPart()}"

class ChannelFilesScreenViewModel : ViewModel() {
    enum class Status { Loading, More, Done, Failed }

    val messages = mutableStateListOf<Message>()
    var status by mutableStateOf(Status.Loading)
        private set
    var kind by mutableStateOf(FileKind.All)

    private var channelId: String? = null
    private var oldest: String? = null
    private var loadJob: Job? = null

    init {
        StoatAPI.wsFrameChannel.onEach { frame ->
            when (frame) {
                is MessageDeleteFrame -> messages.removeAll { it.id == frame.id }
                is Message -> if (
                    frame.channel == channelId &&
                    isNewWithFiles(frame)
                ) messages.add(0, frame)
            }
        }.launchIn(viewModelScope)
    }

    private fun isNewWithFiles(message: Message) =
        !message.attachments.isNullOrEmpty() &&
            messages.none { it.id == message.id } &&
            StoatAPI.userCache[message.author]?.relationship != "Blocked"

    fun open(channelId: String) {
        if (this.channelId == channelId) return
        this.channelId = channelId
        oldest = null
        messages.clear()
        load()
    }

    fun load() {
        val channelId = channelId ?: return
        loadJob?.cancel()
        status = Status.Loading
        loadJob = viewModelScope.launch {
            try {
                var found = 0
                var page = 0
                while (page < MAX_PAGES && found < ENOUGH) {
                    val response = fetchMessagesFromChannel(
                        channelId,
                        limit = PAGE,
                        includeUsers = true,
                        before = oldest,
                        sort = "Latest",
                    )
                    response.users?.forEach { user ->
                        user.id?.let { StoatAPI.userCache.getOrPut(it) { user } }
                    }
                    response.members?.forEach { member ->
                        member.id?.let {
                            if (!StoatAPI.members.hasMember(it.server, it.user)) {
                                StoatAPI.members.setMember(it.server, member)
                            }
                        }
                    }

                    val received = response.messages.orEmpty()
                    val withFiles = received.filter(::isNewWithFiles)
                    messages.addAll(withFiles)
                    found += withFiles.size
                    oldest = received.lastOrNull()?.id ?: oldest
                    page++

                    if (received.size < PAGE) {
                        status = Status.Done
                        return@launch
                    }
                }
                status = Status.More
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("ChannelFilesScreen").e("Failed to load files", e)
                status = Status.Failed
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelFilesScreen(
    navigator: Navigator,
    channelId: String,
    viewModel: ChannelFilesScreenViewModel = koinViewModel(),
) {
    val resultBus = LocalResultEventBus.current

    LaunchedEffect(channelId) { viewModel.open(channelId) }

    val files = viewModel.messages.flatMap { message ->
        message.attachments.orEmpty().filterNot { it.isSticker }.map { message to it }
    }.filter { (_, file) ->
        viewModel.kind == FileKind.All || file.isMedia == (viewModel.kind == FileKind.Media)
    }

    Scaffold(
        topBar = {
            Column {
                AnimatedVisibility(LocalIsConnected.current) {
                    Spacer(
                        Modifier.height(
                            WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        )
                    )
                }
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(Res.string.channel_files),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { navigator.popBackStack() }) {
                            Icon(
                                painter = StoatIcons.Back.painter(),
                                contentDescription = stringResource(Res.string.back),
                            )
                        }
                    },
                )
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FileKind.entries.forEach { kind ->
                        FilterChip(
                            selected = viewModel.kind == kind,
                            onClick = { viewModel.kind = kind },
                            label = {
                                Text(
                                    stringResource(
                                        when (kind) {
                                            FileKind.All -> Res.string.channel_files_all
                                            FileKind.Media -> Res.string.channel_files_media
                                            FileKind.Other -> Res.string.channel_files_other
                                        }
                                    )
                                )
                            },
                        )
                    }
                }
            }
        },
        contentWindowInsets = WindowInsets.zero,
    ) { pv ->
        ScrollingColumn(
            modifier = Modifier.padding(pv).fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues()
                    .calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(files, key = { (message, file) -> "${message.id}/${file.id}" }) { (message, file) ->
                FileEntry(message, file, navigator::navigate) {
                    message.id?.let {
                        resultBus.sendResult(ChannelMessageJump(channelId, it))
                        navigator.popBackStack()
                    }
                }
            }
            // Without a key, or the list would stay at this item as files are added above it
            item {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    when (viewModel.status) {
                        ChannelFilesScreenViewModel.Status.Loading -> CircularProgressIndicator()

                        ChannelFilesScreenViewModel.Status.More -> TextButton(onClick = viewModel::load) {
                            Text(stringResource(Res.string.channel_files_more))
                        }

                        ChannelFilesScreenViewModel.Status.Failed ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = stringResource(Res.string.channel_files_error),
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(onClick = viewModel::load) {
                                    Text(stringResource(Res.string.tap_to_retry))
                                }
                            }

                        ChannelFilesScreenViewModel.Status.Done -> if (files.isEmpty()) {
                            Text(stringResource(Res.string.channel_files_empty))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileEntry(
    message: Message,
    file: AutumnResource,
    navigate: (Route) -> Unit,
    onGoToMessage: () -> Unit,
) {
    val openFile = rememberFileOpener(navigate)
    val clipboard = LocalClipboardManager.current
    val toaster = LocalToaster.current
    val copied = stringResource(Res.string.channel_files_copied)

    Column {
        MessageAttachment(attachment = file, onAttachmentClick = openFile)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (file.isMedia) {
                    Text(
                        text = file.filename.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = listOfNotNull(
                        authorName(message),
                        message.id?.let { formatLongAsTime(ULID.asTimestamp(it)) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = {
                clipboard.setText(AnnotatedString(linkTo(file)))
                if (Platform.needsShowClipboardNotification()) toaster.show(copied)
            }) {
                Icon(
                    painter = StoatIcons.CopyLink.painter(),
                    contentDescription = stringResource(Res.string.channel_files_copy_link),
                )
            }
            IconButton(onClick = onGoToMessage) {
                Icon(
                    painter = StoatIcons.GoToMessage.painter(),
                    contentDescription = stringResource(Res.string.channel_files_go_to_message),
                )
            }
        }
    }
}
