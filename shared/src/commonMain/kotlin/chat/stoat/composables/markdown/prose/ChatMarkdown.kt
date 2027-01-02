package chat.stoat.composables.markdown.prose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import chat.stoat.api.StoatAPI
import chat.stoat.api.internals.EmojiStore
import chat.stoat.api.internals.isUlid
import chat.stoat.core.designsystem.components.RemoteImage
import chat.stoat.core.designsystem.theme.FragmentMono
import chat.stoat.core.model.data.STOAT_FILES
import chat.stoat.core.model.schemas.User
import chat.stoat.internals.Platform
import chat.stoat.internals.resolveTimestamp
import chat.stoat.markdown.CHANNEL_MENTION_ELEMENT_TYPE
import chat.stoat.markdown.CUSTOM_EMOTE_ELEMENT_TYPE
import chat.stoat.markdown.MASS_MENTION_ELEMENT_TYPE
import chat.stoat.markdown.ROLE_MENTION_ELEMENT_TYPE
import chat.stoat.markdown.SPOILER_DELIMITER_TOKEN_TYPE
import chat.stoat.markdown.SPOILER_ELEMENT_TYPE
import chat.stoat.markdown.StoatMarkdownFlavour
import chat.stoat.markdown.TIMESTAMP_ELEMENT_TYPE
import chat.stoat.markdown.USER_MENTION_ELEMENT_TYPE
import chat.stoat.markdown.messageMarkup
import chat.stoat.platform.LocalToaster
import chat.stoat.platform.ToastDuration
import chat.stoat.platform.show
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.link_type_no_intent
import chat.stoat.ui.colour.parseSolidColour
import com.mikepenz.markdown.annotator.DefaultAnnotatorSettings
import com.mikepenz.markdown.annotator.buildMarkdownAnnotatedString
import com.mikepenz.markdown.compose.LocalMarkdownComponents
import com.mikepenz.markdown.compose.MarkdownElement
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.MarkdownAnnotator
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownInlineContent
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState
import io.ratex.compose.RaTeX
import kotlinx.coroutines.launch
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.parser.MarkdownParser
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

internal data class MathEntry(val key: String, val latex: String, val displayMode: Boolean) {
    val cacheKey get() = MathKey(latex, displayMode)
}

private const val CONCEALED_INLINE_PREFIX = "concealed:"

internal fun collectMathEntries(node: ASTNode, content: String): List<MathEntry> {
    if (!Platform.supportsMathRendering()) return emptyList()
    val entries = mutableListOf<MathEntry>()
    node.children.forEach { child ->
        when (child.type) {
            GFMElementTypes.INLINE_MATH -> {
                val latex = child.getTextInNode(content).toString().removeSurrounding("$")
                entries += MathEntry("math:i:$latex", latex, false)
            }

            GFMElementTypes.BLOCK_MATH -> {
                val latex = child.getTextInNode(content).toString().removeSurrounding("$$").trim()
                entries += MathEntry("math:b:$latex", latex, true)
            }

            else -> entries += collectMathEntries(child, content)
        }
    }
    return entries
}

private fun collectEmoteUlids(node: ASTNode, content: String): List<String> {
    val ulids = mutableListOf<String>()
    node.children.forEach { child ->
        when (child.type) {
            CUSTOM_EMOTE_ELEMENT_TYPE -> ulids += child.getTextInNode(content).toString()
                .removeSurrounding(":")

            else -> ulids += collectEmoteUlids(child, content)
        }
    }
    return ulids
}

@Composable
fun ChatMarkdown(
    content: String,
    serverId: String? = null,
    fontSizeMultiplier: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val processed = remember(content) { messageMarkup(content) }
    val flavour = remember(processed) { StoatMarkdownFlavour(processed) }
    val markdownState = rememberMarkdownState(
        content = processed,
        flavour = flavour,
        parser = remember(flavour) { MarkdownParser(flavour) },
        immediate = true,
    )
    val state by markdownState.state.collectAsState()
    ChatMarkdown(
        state = state,
        serverId = serverId,
        fontSizeMultiplier = fontSizeMultiplier,
        modifier = modifier
    )
}

@Composable
fun ChatMarkdown(
    state: State,
    serverId: String? = null,
    fontSizeMultiplier: Float = 1f,
    modifier: Modifier = Modifier
) {
    val linkTypeNoIntentText = stringResource(Res.string.link_type_no_intent)
    val fontSize = LocalTextStyle.current.fontSize * fontSizeMultiplier
    val actions = koinInject<ChatMarkdownActions>()
    val toaster = LocalToaster.current
    val density = LocalDensity.current
    val fontSizePx = with(density) { fontSize.toPx() }
    val scope = rememberCoroutineScope()
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val spoilerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    val revealedSpoilers = remember(state) { mutableStateMapOf<Int, Boolean>() }
    val mathEntries = remember(state) {
        (state as? State.Success)?.let {
            collectMathEntries(it.node, it.content).distinctBy { e -> e.key }
        } ?: emptyList()
    }
    val emoteUlids = remember(state) {
        (state as? State.Success)?.let {
            collectEmoteUlids(it.node, it.content).distinct()
        } ?: emptyList()
    }
    LaunchedEffect(mathEntries, onSurfaceArgb) {
        mathEntries.forEach { MathCache.parseColoured(it.cacheKey, onSurfaceArgb) }
    }
    val mentionLinkStyle = remember(primaryColor) {
        TextLinkStyles(
            SpanStyle(
                color = primaryColor,
                background = primaryColor.copy(alpha = 0.2f)
            )
        )
    }
    val textLinkStyle = remember(primaryColor) {
        TextLinkStyles(
            SpanStyle(
                color = primaryColor,
                textDecoration = TextDecoration.Underline,
            )
        )
    }
    val codeFontFamily = FragmentMono
    val codeSpanStyle = remember(fontSize, surfaceVariantColor, codeFontFamily) {
        SpanStyle(
            background = surfaceVariantColor,
            fontFamily = codeFontFamily,
            fontSize = fontSize,
        )
    }
    val annotator = remember(
        serverId,
        mentionLinkStyle,
        surfaceVariantColor,
        textLinkStyle,
        codeSpanStyle,
        revealedSpoilers,
    ) {
        var concealedSpoilerDepth = 0
        // The innermost decoration is the only one drawn, so it has to have those around it too
        var decoration = TextDecoration.None
        lateinit var spoilerAwareAnnotator: MarkdownAnnotator
        spoilerAwareAnnotator = markdownAnnotator { content, child ->
            when (child.type) {
                SPOILER_ELEMENT_TYPE -> {
                    val spoilerId = child.startOffset
                    val revealed = revealedSpoilers[spoilerId] == true
                    if (revealed) {
                        buildMarkdownAnnotatedString(
                            content = content,
                            children = child.children.drop(1).dropLast(1),
                            annotatorSettings = DefaultAnnotatorSettings(
                                linkTextSpanStyle = textLinkStyle,
                                codeSpanStyle = codeSpanStyle,
                                annotator = spoilerAwareAnnotator,
                            ),
                        )
                    } else {
                        val concealedContent = buildAnnotatedString {
                            concealedSpoilerDepth++
                            try {
                                buildMarkdownAnnotatedString(
                                    content = content,
                                    children = child.children.drop(1).dropLast(1),
                                    annotatorSettings = DefaultAnnotatorSettings(
                                        linkTextSpanStyle = textLinkStyle,
                                        codeSpanStyle = codeSpanStyle,
                                        annotator = spoilerAwareAnnotator,
                                    ),
                                )
                            } finally {
                                concealedSpoilerDepth--
                            }
                        }.flatMapAnnotations { annotation ->
                            if (annotation.item is LinkAnnotation) emptyList()
                            else listOf(annotation)
                        }
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = "$SPOILER_LINK_TAG_PREFIX$spoilerId",
                                linkInteractionListener = LinkInteractionListener {
                                    revealedSpoilers[spoilerId] = true
                                },
                            )
                        ) {
                            append(concealedContent)
                        }
                    }
                    true
                }

                GFMElementTypes.STRIKETHROUGH, MarkdownElementTypes.STRONG -> {
                    val own = when {
                        child.type == GFMElementTypes.STRIKETHROUGH -> TextDecoration.LineThrough
                        content[child.startOffset] == '_' -> TextDecoration.Underline
                        else -> return@markdownAnnotator false
                    }
                    val outer = decoration
                    decoration = TextDecoration.combine(listOf(outer, own))
                    try {
                        withStyle(SpanStyle(textDecoration = decoration)) {
                            buildMarkdownAnnotatedString(
                                content = content,
                                node = child,
                                annotatorSettings = DefaultAnnotatorSettings(
                                    linkTextSpanStyle = textLinkStyle,
                                    codeSpanStyle = codeSpanStyle,
                                    annotator = spoilerAwareAnnotator,
                                ),
                            )
                        }
                    } finally {
                        decoration = outer
                    }
                    true
                }

                // They'd be left out
                MarkdownTokenTypes.HTML_TAG -> {
                    append(child.getTextInNode(content))
                    true
                }

                MarkdownElementTypes.INLINE_LINK -> {
                    // The library doesn't know links in <>
                    val destination = child.findChildOfType(MarkdownElementTypes.AUTOLINK)
                    val label = child.findChildOfType(MarkdownElementTypes.LINK_TEXT)
                    if (destination == null || label == null) return@markdownAnnotator false
                    val url = destination.getTextInNode(content).toString().removeSurrounding("<", ">")
                    withLink(LinkAnnotation.Url(url, textLinkStyle)) {
                        buildMarkdownAnnotatedString(
                            content = content,
                            children = label.children.drop(1).dropLast(1),
                            annotatorSettings = DefaultAnnotatorSettings(
                                linkTextSpanStyle = textLinkStyle,
                                codeSpanStyle = codeSpanStyle,
                                annotator = spoilerAwareAnnotator,
                            ),
                        )
                    }
                    true
                }

                SPOILER_DELIMITER_TOKEN_TYPE -> {
                    append(child.getTextInNode(content))
                    true
                }

                CUSTOM_EMOTE_ELEMENT_TYPE -> {
                    val ulid = child.getTextInNode(content).toString().removeSurrounding(":")
                    val name = StoatAPI.emojiCache[ulid]?.name ?: ":$ulid:"
                    val prefix = if (concealedSpoilerDepth > 0) CONCEALED_INLINE_PREFIX else ""
                    appendInlineContent("${prefix}emote:$ulid", name)
                    true
                }

                GFMElementTypes.INLINE_MATH -> {
                    val latex = child.getTextInNode(content).toString().removeSurrounding("$")
                    if (MathCache.isUnreadable(MathKey(latex, displayMode = false))) {
                        withStyle(codeSpanStyle) { append(child.getTextInNode(content)) }
                    } else if (latex.isNotEmpty()) {
                        val prefix =
                            if (concealedSpoilerDepth > 0) CONCEALED_INLINE_PREFIX else ""
                        appendInlineContent("${prefix}math:i:$latex", latex)
                    }
                    true
                }

                GFMElementTypes.BLOCK_MATH -> {
                    val latex =
                        child.getTextInNode(content).toString().removeSurrounding("$$").trim()
                    if (MathCache.isUnreadable(MathKey(latex, displayMode = true))) {
                        withStyle(codeSpanStyle) { append(child.getTextInNode(content)) }
                    } else if (latex.isNotEmpty()) {
                        val prefix =
                            if (concealedSpoilerDepth > 0) CONCEALED_INLINE_PREFIX else ""
                        appendInlineContent("${prefix}math:b:$latex", latex)
                    }
                    true
                }

                USER_MENTION_ELEMENT_TYPE -> {
                    val raw = child.getTextInNode(content).toString()
                    val ulid = raw.substring(2, raw.length - 1)
                    val member = serverId?.let { StoatAPI.members.getMember(it, ulid) }
                    val displayName = member?.nickname
                        ?: StoatAPI.userCache[ulid]?.let { User.resolveDefaultName(it) }
                        ?: ulid
                    withLink(LinkAnnotation.Url("stoat-user://$ulid", mentionLinkStyle)) {
                        append("@$displayName")
                    }
                    true
                }

                CHANNEL_MENTION_ELEMENT_TYPE -> {
                    val raw = child.getTextInNode(content).toString()
                    val channelId = raw.substring(2, raw.length - 1)
                    val channelName = StoatAPI.channelCache[channelId]?.name ?: channelId
                    withLink(LinkAnnotation.Url("stoat-channel://$channelId", mentionLinkStyle)) {
                        append("#$channelName")
                    }
                    true
                }

                ROLE_MENTION_ELEMENT_TYPE -> {
                    val raw = child.getTextInNode(content).toString()
                    val roleId = raw.substring(2, raw.length - 1)
                    if (roleId.isUlid()) {
                        val role = serverId?.let { StoatAPI.serverCache[it]?.roles?.get(roleId) }
                        val roleColor = role?.colour
                            ?.takeIf { !it.contains("gradient") }
                            ?.let(::parseSolidColour)
                            ?: primaryColor
                        withStyle(
                            SpanStyle(
                                color = roleColor,
                                background = roleColor.copy(alpha = 0.2f)
                            )
                        ) {
                            append("@${role?.name ?: roleId}")
                        }
                    } else {
                        append(raw)
                    }
                    true
                }

                MASS_MENTION_ELEMENT_TYPE -> {
                    val raw = child.getTextInNode(content).toString()
                    val displayText = if (raw.contains("EVERYONE")) "@everyone" else "@online"
                    withStyle(
                        SpanStyle(
                            color = primaryColor,
                            background = primaryColor.copy(alpha = 0.2f)
                        )
                    ) {
                        append(displayText)
                    }
                    true
                }

                TIMESTAMP_ELEMENT_TYPE -> {
                    val raw = child.getTextInNode(content).toString()
                    val inner = raw.removePrefix("<t:").removeSuffix(">")
                    val parts = inner.split(":", limit = 2)
                    val epochSeconds = parts[0].toLongOrNull()
                    if (epochSeconds == null) {
                        append(raw)
                    } else {
                        val style = parts.getOrNull(1)
                        withLink(
                            LinkAnnotation.Url(
                                "stoat-timestamp://$epochSeconds",
                                TextLinkStyles(SpanStyle(background = surfaceVariantColor))
                            )
                        ) {
                            append(resolveTimestamp(epochSeconds, style))
                        }
                    }
                    true
                }

                else -> false
            }
        }
        spoilerAwareAnnotator
    }
    val platformUriHandler = LocalUriHandler.current
    val uriHandler = remember(scope, serverId, platformUriHandler, actions) {
        object : UriHandler {
            override fun openUri(uri: String) {
                when {
                    uri.startsWith("stoat-user://") -> {
                        val ulid = uri.removePrefix("stoat-user://")
                        scope.launch { actions.openUser(ulid, serverId) }
                    }

                    uri.startsWith("stoat-channel://") -> {
                        val channelId = uri.removePrefix("stoat-channel://")
                        scope.launch { actions.openChannel(channelId) }
                    }

                    uri.startsWith("stoat-timestamp://") -> {
                        val epochSeconds = uri.removePrefix("stoat-timestamp://").toLongOrNull()
                        if (epochSeconds != null) {
                            toaster.show(resolveTimestamp(epochSeconds, "F"), ToastDuration.Long)
                        }
                    }

                    else -> scope.launch {
                        if (actions.openInAppLink(uri)) return@launch
                        try {
                            platformUriHandler.openUri(uri)
                        } catch (_: IllegalArgumentException) {
                            toaster.show(linkTypeNoIntentText)
                        }
                    }
                }
            }
        }
    }
    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        Markdown(
            state = state,
            annotator = annotator,
            typography = markdownTypography(
                h1 = MaterialTheme.typography.headlineLarge,
                h2 = MaterialTheme.typography.headlineMedium,
                h3 = MaterialTheme.typography.headlineSmall,
                h4 = MaterialTheme.typography.titleLarge,
                h5 = MaterialTheme.typography.titleMedium,
                h6 = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal,
                    fontSize = MaterialTheme.typography.bodySmall.fontSize * fontSizeMultiplier,
                ),
                text = MaterialTheme.typography.bodyLarge.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize * fontSizeMultiplier),
                paragraph = MaterialTheme.typography.bodyLarge.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize * fontSizeMultiplier),
                code = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = FragmentMono,
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * fontSizeMultiplier
                ),
                inlineCode = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = FragmentMono,
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * fontSizeMultiplier
                ),
                textLink = textLinkStyle,
            ),
            padding = markdownPadding(list = 0.dp, listItemTop = 1.dp, listItemBottom = 1.dp),
            inlineContent = markdownInlineContent(
                buildMap {
                    mathEntries.forEach { entry ->
                        val measured = MathCache.size(entry.cacheKey, fontSizePx)
                        val (widthSp, heightSp) = if (measured != null) {
                            with(density) { measured.width.toSp() to measured.height.toSp() }
                        } else {
                            // Most formulas are about one line tall
                            val width = if (entry.displayMode) 16f else 4f
                            fontSize * width to fontSize * 1.5f
                        }
                        put(
                            entry.key, InlineTextContent(
                                Placeholder(
                                    width = widthSp,
                                    height = heightSp,
                                    placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                                )
                            ) {
                                MathCache.coloured(entry.cacheKey, onSurfaceArgb)?.let {
                                    RaTeX(displayList = it, fontSize = fontSize)
                                }
                            })
                        put(
                            "$CONCEALED_INLINE_PREFIX${entry.key}",
                            InlineTextContent(
                                Placeholder(
                                    width = widthSp,
                                    height = heightSp,
                                    placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                                )
                            ) { Box(Modifier.fillMaxSize()) },
                        )
                    }
                    emoteUlids.forEach { ulid ->
                        val placeholder = Placeholder(
                            width = fontSize * 1.5f,
                            height = fontSize * 1.5f,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                        put(
                            "emote:$ulid", InlineTextContent(
                                placeholder
                            ) { _ ->
                                val emote = StoatAPI.emojiCache[ulid]
                                if (emote == null) {
                                    LaunchedEffect(ulid) { EmojiStore.get(ulid) }
                                } else {
                                    with(LocalDensity.current) {
                                        RemoteImage(
                                            url = "$STOAT_FILES/emojis/$ulid",
                                            description = emote.name,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .width((fontSize * 1.5f).toDp())
                                                .height((fontSize * 1.5f).toDp())
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                ) {
                                                    scope.launch { actions.openEmoteInfo(ulid) }
                                                },
                                        )
                                    }
                                }
                            })
                        put(
                            "${CONCEALED_INLINE_PREFIX}emote:$ulid",
                            InlineTextContent(placeholder) { Box(Modifier.fillMaxSize()) },
                        )
                    }
                }
            ),
            components = markdownComponents(
                text = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.text,
                        spoilerColor = spoilerColor,
                    )
                },
                paragraph = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.paragraph,
                        spoilerColor = spoilerColor,
                    )
                },
                heading1 = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.h1,
                        spoilerColor = spoilerColor,
                        contentChildType = MarkdownTokenTypes.ATX_CONTENT,
                        isHeading = true,
                    )
                },
                heading2 = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.h2,
                        spoilerColor = spoilerColor,
                        contentChildType = MarkdownTokenTypes.ATX_CONTENT,
                        isHeading = true,
                    )
                },
                heading3 = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.h3,
                        spoilerColor = spoilerColor,
                        contentChildType = MarkdownTokenTypes.ATX_CONTENT,
                        isHeading = true,
                    )
                },
                heading4 = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.h4,
                        spoilerColor = spoilerColor,
                        contentChildType = MarkdownTokenTypes.ATX_CONTENT,
                        isHeading = true,
                    )
                },
                heading5 = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.h5,
                        spoilerColor = spoilerColor,
                        contentChildType = MarkdownTokenTypes.ATX_CONTENT,
                        isHeading = true,
                    )
                },
                // Discord's small text, see DiscordMarkup.kt
                heading6 = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.h6,
                        spoilerColor = spoilerColor,
                        contentChildType = MarkdownTokenTypes.ATX_CONTENT,
                        isHeading = false,
                    )
                },
                setextHeading1 = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.h1,
                        spoilerColor = spoilerColor,
                        contentChildType = MarkdownTokenTypes.SETEXT_CONTENT,
                        isHeading = true,
                    )
                },
                setextHeading2 = {
                    SpoilerMarkdownText(
                        content = it.content,
                        node = it.node,
                        style = it.typography.h2,
                        spoilerColor = spoilerColor,
                        contentChildType = MarkdownTokenTypes.SETEXT_CONTENT,
                        isHeading = true,
                    )
                },
                blockQuote = { model ->
                    // The library's has a full empty line between any two blocks
                    val barColor = MaterialTheme.colorScheme.onSurface
                    val blocks = LocalMarkdownComponents.current
                    Column(
                        Modifier.drawBehind {
                            val x = 2.dp.toPx()
                            drawLine(barColor, Offset(x, 2.dp.toPx()), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                        }.padding(start = 16.dp, top = 2.dp)
                    ) {
                        model.node.children.forEach { MarkdownElement(it, blocks, model.content, includeSpacer = true) }
                    }
                },
                image = {},
                inlineImage = {},
                codeBlock = {
                    val code = it.content.substring(it.node.startOffset, it.node.endOffset).replaceIndent()
                    CodeBlock(language = null, code = code, style = it.typography.code)
                },
                codeFence = {
                    val (language, code) = codeInFence(it.content, it.node)
                    CodeBlock(language = language, code = code, style = it.typography.code)
                },
            ),
            modifier = modifier,
        )
    }
}

private val QUOTE_SIGNS = Regex("^( {0,3}> ?)+")

/** The language and the code of a block, without the signs of a quote around it. */
internal fun codeInFence(content: String, node: ASTNode): Pair<String?, String> {
    val isQuoted = generateSequence(node.parent) { it.parent }.any { it.type == MarkdownElementTypes.BLOCK_QUOTE }
    fun withoutQuote(line: String) = if (isQuoted) line.replace(QUOTE_SIGNS, "") else line
    // In a list, all lines are as far in as the first one
    val before = content.substring(content.lastIndexOf('\n', (node.startOffset - 1).coerceAtLeast(0)) + 1, node.startOffset)
    val indent = withoutQuote(before).length
    val lines = content.substring(node.startOffset, node.endOffset).lines().mapIndexed { index, line ->
        val own = withoutQuote(line)
        if (index == 0) own else own.drop(own.take(indent).takeWhile { it == ' ' }.length)
    }
    val fence = lines.first().trim().takeWhile { it == '`' || it == '~' }
    val code = if (lines.size > 1 && lines.last().trim().startsWith(fence)) lines.drop(1).dropLast(1) else lines.drop(1)
    return lines.first().trim().removePrefix(fence).trim().ifEmpty { null } to code.joinToString("\n")
}
