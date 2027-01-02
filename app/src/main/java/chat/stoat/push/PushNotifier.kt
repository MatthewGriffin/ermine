package chat.stoat.push

import chat.stoat.composables.markdown.withoutFormatting
import chat.stoat.c2dm.ReplyReceiver
import chat.stoat.c2dm.MarkAsReadReceiver
import chat.stoat.shared.resources.notification_unreadable
import chat.stoat.core.model.data.ActiveInstance
import android.app.Notification
import android.content.ContextWrapper
import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import chat.stoat.BuildConfig
import chat.stoat.R
import chat.stoat.activities.MainActivity
import chat.stoat.api.StoatAPI
import chat.stoat.api.internals.ULID
import chat.stoat.api.routes.channel.fetchSingleChannel
import chat.stoat.api.routes.channel.fetchSingleMessage
import chat.stoat.api.routes.server.fetchMember
import chat.stoat.api.routes.user.getOrFetchUser
import chat.stoat.c2dm.ChannelRegistrator.Companion.CHANNEL_ID_GROUP_CONVERSATIONS_MESSAGES
import chat.stoat.core.model.data.STOAT_FILES
import chat.stoat.internals.extensions.getStringBlocking
import chat.stoat.persistence.Database
import chat.stoat.persistence.KVStorage
import chat.stoat.persistence.SqlStorage
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.channel_context_sheet_actions_mark_read
import chat.stoat.shared.resources.message_context_sheet_actions_reply
import co.touchlab.kermit.Logger
import com.bumptech.glide.Glide
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

private val LETTER_ICON_COLORS = intArrayOf(
    0xFF1565C0.toInt(),
    0xFF2E7D32.toInt(),
    0xFF6A1B9A.toInt(),
    0xFFC62828.toInt(),
    0xFF00838F.toInt(),
    0xFFE65100.toInt(),
    0xFF4527A0.toInt(),
    0xFF283593.toInt(),
)

private fun generateLetterBitmap(name: String, sizePx: Int = 256): Bitmap {
    val letter = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val color = LETTER_ICON_COLORS[abs(name.hashCode()) % LETTER_ICON_COLORS.size]

    val bitmap = createBitmap(sizePx, sizePx)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.color = color
    canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)

    paint.color = Color.WHITE
    paint.textSize = sizePx * 0.45f
    paint.textAlign = Paint.Align.CENTER
    paint.typeface = Typeface.DEFAULT_BOLD
    val bounds = Rect()
    paint.getTextBounds(letter, 0, 1, bounds)
    canvas.drawText(letter, sizePx / 2f, sizePx / 2f + bounds.height() / 2f - bounds.bottom, paint)

    return bitmap
}

object NotificationID {
    const val NEW_MESSAGE = 0
}

private const val FRIENDS_GROUP = "friends"
private const val FRIENDS_TAG = "friends:"

/** Shows notifications for push messages. Loads images, so never call it on the main thread. */
class PushNotifier(context: Context) : ContextWrapper(context.applicationContext) {
    /** Also signs the app's requests, as nothing has yet when a message is what started it. */
    private val isSignedIn: Boolean
        get() = runBlocking { KVStorage(this@PushNotifier).get("sessionToken") }
            ?.also(StoatAPI::setSessionHeader) != null

    fun show(content: String) {
        if (!isSignedIn) return
        when (val payload = PushPayload.parse(content)) {
            is PushPayload.Message -> showMessage(payload)
            is PushPayload.Notice -> showNotice(payload.title, payload.body, opensFriends = payload.isAboutFriends)
            null -> Logger.withTag("PushNotifier").w { "Ignoring push message that is not from this server" }
        }
    }

    /** Something arrived that this phone cannot decrypt. Better to say so than to stay silent. */
    fun showUnreadable() {
        if (!isSignedIn) return
        showNotice(null, getStringBlocking(Res.string.notification_unreadable), tag = "unreadable")
    }

    private fun showNotice(title: String?, body: String, tag: String = body, opensFriends: Boolean = false) {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            // By its action, as intents that differ only in their extras replace each other
            Intent(this, MainActivity::class.java).apply { if (opensFriends) action = MainActivity.ACTION_OPEN_FRIENDS },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun builder(text: String) = NotificationCompat.Builder(this, CHANNEL_ID_GROUP_CONVERSATIONS_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification_monochrome)
            .setContentTitle(title ?: ActiveInstance.current.displayName)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        if (!opensFriends) return post(tag, builder(body).build())
        // Android bundles what has no group of its own with messages, and pressing that only opens the app
        post(FRIENDS_TAG + body, builder(body).setGroup(FRIENDS_GROUP).build())
        post(
            FRIENDS_TAG,
            builder(body)
                .setGroup(FRIENDS_GROUP)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .build(),
        )
    }

    /** For when someone looks at their friends anyway. */
    fun clearFriends() {
        val manager = NotificationManagerCompat.from(this)
        manager.activeNotifications.mapNotNull { it.tag }.filter { it.startsWith(FRIENDS_TAG) }
            .forEach { manager.cancel(it, NotificationID.NEW_MESSAGE) }
    }

    private fun post(tag: String, notification: Notification) {
        if (ActivityCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) return
        NotificationManagerCompat.from(this).notify(tag, NotificationID.NEW_MESSAGE, notification)
    }

    /**
     * What the sender goes by in the channel. The server only sends their username, so this usually
     * has to ask it for the rest.
     */
    private suspend fun senderName(message: PushPayload.Message, serverId: String?): String {
        message.displayName?.let { return it }
        val found = withTimeoutOrNull(4.seconds) {
            runCatching {
                val authorId = message.authorId.takeIf { it != message.authorName }
                    ?: fetchSingleMessage(message.channelId, message.messageId).author
                    ?: return@runCatching null
                val user = getOrFetchUser(authorId)
                // Webhooks and the server itself have no account to look up.
                if (user.username != message.authorName) return@runCatching null

                val nickname = serverId?.let {
                    runCatching {
                        (StoatAPI.members.getMember(it, authorId)
                            ?: fetchMember(it, authorId, pure = true)).nickname
                    }.getOrNull()
                }
                nickname ?: user.displayName
            }.getOrNull()
        }
        return found?.takeIf { it.isNotBlank() } ?: message.authorName
    }

    private fun showMessage(message: PushPayload.Message) {
        val channelId = message.channelId
        val messageId = message.messageId
        val authorId = message.authorId
        val image = message.authorIcon
        val body = withoutFormatting(message.body, hideSpoilers = true).ifBlank { message.body }

        val messageTimestamp = ULID.asTimestamp(messageId)

        val db = Database(SqlStorage.driver)

        val authorName = runBlocking {
            senderName(
                message,
                message.serverId ?: db.channelQueries.findById(channelId).executeAsOneOrNull()?.server
            )
        }

        fun serverPrefix(serverId: String?): String? {
            if (serverId == null) return null
            return db.serverQueries.findById(serverId).executeAsOneOrNull()?.name
        }

        fun formatChannelName(type: String, name: String?, serverId: String?): String {
            val base = when (type) {
                "DirectMessage" -> return authorName
                "TextChannel" -> "#${name}"
                else -> name ?: return authorName
            }
            val prefix = serverPrefix(serverId) ?: return base
            return "$prefix · $base"
        }

        val channelName = db.channelQueries.findById(channelId).executeAsOneOrNull()?.let {
            formatChannelName(it.channelType, it.name, it.server)
        } ?: runBlocking {
            runCatching { fetchSingleChannel(channelId) }.getOrNull()?.let {
                formatChannelName(
                    it.channelType?.value ?: "",
                    it.name,
                    it.server
                )
            } ?: authorName
        }

        fun loadBitmap(url: String) = Glide.with(this)
            .asBitmap()
            .load(url)
            .circleCrop()
            .submit()
            .get()

        val kv = KVStorage(this)
        val selfId = runBlocking { kv.get("selfId") }.orEmpty()
        val selfName = runBlocking { kv.get("selfName") }.orEmpty()
        val selfAvatarUrl = runBlocking { kv.get("selfAvatarUrl") }

        val selfBitmap: Bitmap = if (!selfAvatarUrl.isNullOrEmpty()) {
            runCatching { loadBitmap(selfAvatarUrl) }.getOrNull()
                ?: generateLetterBitmap(selfName.ifEmpty { "?" })
        } else {
            generateLetterBitmap(selfName.ifEmpty { "?" })
        }

        val self = Person.Builder()
            .setBot(false)
            .setKey(selfId.ifEmpty { "self" })
            .setIcon(IconCompat.createWithBitmap(selfBitmap))
            .setName(selfName.ifEmpty { "Me" })
            .build()

        val dbChannel = db.channelQueries.findById(channelId).executeAsOneOrNull()

        val authorBitmap = runCatching { loadBitmap(image) }.getOrElse { generateLetterBitmap(authorName) }
        val conversationBitmap: Bitmap = when (dbChannel?.channelType) {
            "TextChannel", "VoiceChannel" -> {
                val server =
                    dbChannel.server?.let { db.serverQueries.findById(it).executeAsOneOrNull() }
                val iconUrl = server?.iconId?.let { "$STOAT_FILES/icons/$it" }
                iconUrl?.let { runCatching { loadBitmap(it) }.getOrNull() }
                    ?: generateLetterBitmap(server?.name ?: channelName)
            }

            "Group" -> {
                val iconUrl = dbChannel.iconId?.let { "$STOAT_FILES/icons/$it" }
                iconUrl?.let { runCatching { loadBitmap(it) }.getOrNull() }
                    ?: generateLetterBitmap(dbChannel.name ?: channelName)
            }

            else -> authorBitmap
        }

        val author = Person.Builder()
            .setBot(false)
            .setKey(authorId)
            .setIcon(IconCompat.createWithBitmap(authorBitmap))
            .setName(authorName)
            .build()

        val shortcutId = "${BuildConfig.APPLICATION_ID}.channel.$channelId"

        val conversationIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra("channelId", channelId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        val shortcut = ShortcutInfoCompat.Builder(this, shortcutId)
            .setShortLabel(channelName)
            .setLongLabel(channelName)
            .setIcon(IconCompat.createWithBitmap(conversationBitmap))
            .setIntent(conversationIntent)
            .setLongLived(true)
            .setPerson(author)
            .build()

        ShortcutManagerCompat.pushDynamicShortcut(this, shortcut)

        val remoteInput = RemoteInput.Builder("content").run {
            setLabel(getStringBlocking(Res.string.message_context_sheet_actions_reply))
            build()
        }

        val replyIntent = Intent(this, ReplyReceiver::class.java).apply {
            putExtra("channelId", channelId)
        }

        val replyAction: NotificationCompat.Action =
            NotificationCompat.Action.Builder(
                R.drawable.ic_reply_24dp,
                getStringBlocking(Res.string.message_context_sheet_actions_reply),
                PendingIntent.getBroadcast(
                    this,
                    channelId.hashCode(),
                    replyIntent,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
                .addRemoteInput(remoteInput)
                .build()

        val markAsReadIntent = Intent(this, MarkAsReadReceiver::class.java).apply {
            putExtra("channelId", channelId)
            putExtra("messageId", messageId)
        }

        val markAsReadAction: NotificationCompat.Action =
            NotificationCompat.Action.Builder(
                R.drawable.ic_mark_chat_read_24dp,
                getStringBlocking(Res.string.channel_context_sheet_actions_mark_read),
                PendingIntent.getBroadcast(
                    this,
                    channelId.hashCode() xor 1,
                    markAsReadIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
                .build()

        val contentIntent = PendingIntent.getActivity(
            this,
            channelId.hashCode(),
            conversationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val existingStyle = NotificationManagerCompat.from(this)
            .activeNotifications
            .firstOrNull { it.tag == channelId && it.id == NotificationID.NEW_MESSAGE }
            ?.notification
            ?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }

        val messagingStyle = (existingStyle ?: NotificationCompat.MessagingStyle(self))
            .setGroupConversation(dbChannel?.channelType != "DirectMessage")
            .setConversationTitle(channelName)
            .addMessage(body, messageTimestamp, author)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID_GROUP_CONVERSATIONS_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification_monochrome)
            .setContentTitle(authorName)
            .setContentText(body)
            .setContentIntent(contentIntent)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setStyle(messagingStyle)
            .addAction(replyAction)
            .addAction(markAsReadAction)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        // Android 11 bubbles
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setShortcutId(shortcutId)
            builder.setLocusId(LocusIdCompat(shortcutId))

            val bubbleIntent = PendingIntent.getActivity(
                this,
                channelId.hashCode(),
                conversationIntent,
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val bubbleMetadata = NotificationCompat.BubbleMetadata.Builder(
                bubbleIntent,
                IconCompat.createWithBitmap(conversationBitmap)
            )
                .setDesiredHeight(600)
                .setAutoExpandBubble(false)
                .setSuppressNotification(false)
                .build()

            builder.setBubbleMetadata(bubbleMetadata)
        }

        post(channelId, builder.build())
    }
}
