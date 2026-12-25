package com.mtga.app.ui.component

import androidx.compose.foundation.combinedClickable
import com.mtga.app.ui.theme.innerZone
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import com.mtga.app.ui.theme.LocalDisplayPrefs
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.testTag
import com.mtga.app.core.model.QuotedPost
import com.mtga.app.data.repository.SensitiveChecks
import com.mtga.app.data.repository.hasMedia
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mtga.app.core.media.rememberMediaSource
import com.mtga.app.core.model.CommunityNote
import com.mtga.app.core.model.LinkCard
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Poll
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.core.model.VerifiedType
import com.mtga.app.feature.post.colourHashtags
import androidx.compose.ui.graphics.vector.ImageVector
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.icon.MtgaIcons
import android.icu.text.CompactDecimalFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * A post: a header with the avatar, the name, then the handle and time, and
 * the content under it on the whole width of the card. Media carries its own download control, since
 * saving a picture is the single most common thing people want from a client
 * like this and burying it in a long press is hostile.
 */
@Composable
fun PostCard(
    post: Post,
    onClick: () -> Unit,
    onOpenLink: (String) -> Unit,
    onDownload: (MediaItem) -> Unit,
    onOpenMedia: (index: Int) -> Unit = {},
    showStats: Boolean = true,
    /** Arrived since the last visit and not yet scrolled past. */
    unread: Boolean = false,
    /** Already read (ReadMarks): in a feed the text is dimmed; the post's own page leaves it false (point 77). */
    read: Boolean = false,
    /** Opens the author's profile when the name row or the avatar is tapped (a repost's author for a repost); null leaves the header opening the post. */
    onOpenProfile: ((String) -> Unit)? = null,
    /** The words typed in Search, marked in the text; empty marks nothing (Frontr's PostCard `marks`). */
    marks: String = "",
    /** In a feed a text longer than [MAX_POST_LINES] is cut there with Show more; the post's own page passes false. */
    limitLines: Boolean = true,
    modifier: Modifier = Modifier
) {
    val compact = LocalDisplayPrefs.current.compact
    // A long text opened by Show more, kept per post for as long as the screen lives, and shared with the long press's
    // copy: Magisk's `var expanded by rememberSaveable(item.module.base.name)` (ModuleScreen.kt#ModuleItem), as Frontr's
    // PostCard keeps it (requests.md point 82).
    // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#PostCard
    // not ported: override and its ContentHider (X's spoilers do not exist; MTGA's ContentHider waits for the mark),
    // onOpenUser (X's post header has one name), Reddit's title (an X post has none)
    var expanded by rememberSaveable(post.id) { mutableStateOf(false) }
    // X's mark, the post's own or the one read since (SensitiveChecks): a post read sensitive draws nothing at all.
    val mark = post.sensitive ?: rememberKnownMark(post.id)
    if (mark == true) return
    // Media wait for the mark: one pane in their place, nothing of them composed, so nothing requested.
    val markUi = rememberMarkUI(post.id, waits = mark == null && post.hasMedia)
    // A post is an object, so it gets a container of its own with air around
    // it, the same rounded zone the settings sections use. The hairline that
    // used to separate two posts is gone with it: two zones with a gap read as
    // two things without needing a line drawn between them.
    val shape = ShapeDefaults.ExtraLarge
    val tap = rememberHaptics()
    // A tap opens the post, a long press the suite's long press menu, see PostActions. Its Save media saves only
    // what the card shows: nothing while the mark is not read.
    val markNow by rememberUpdatedState(mark)
    val download = remember(onDownload) { { item: MediaItem -> if (markNow == false) onDownload(item) } }
    val actions = rememberPostActions(post, download)
    // The zone is drawn twice, as SMS's ThreadScreen.kt draws its bubble (in place, and again as the held copy
    // without click handlers): [outer] places it, [clicks] is what the column answers to.
    // The copy flies no avatar to the opened post (one shared key, one element) and plays no film of its own.
    val zone: @Composable (Modifier, Modifier, Boolean) -> Unit = { outer, clicks, copy ->
    ZoneSurface(
        modifier = outer,
        shape = shape
    ) {
        Column(
            clicks.padding(horizontal = 16.dp, vertical = if (compact) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)
        ) {
            post.contextLine()?.let { ContextLine(it, icon = if (post.isPinned) MtgaIcons.Pin else null) }

            // Header as PostDetailScreen.kt's PostBody (https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/post/PostDetailScreen.kt#PostBody):
            // the avatar, then the name with @handle under it. The time joins the handle line, and the dot the name.
            // PostBody's profile tap (a Surface there) is a combinedClickable here, so the long press still holds the post
            // (requests.md point 68; behaviour of Tusky's StatusBaseViewHolder#setupWithStatus: the avatar and the name
            // open the account, https://github.com/tuskyapp/Tusky/blob/develop/app/src/main/java/com/keylesspalace/tusky/adapter/StatusBaseViewHolder.java#setupWithStatus).
            val headerTap = if (onOpenProfile != null && !copy) {
                Modifier
                    .clip(ShapeDefaults.Large)
                    .combinedClickable(onClick = { tap.tick(); onOpenProfile(post.authorHandle) }, onLongClick = actions::open)
            } else Modifier
            Row(
                modifier = headerTap,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Avatar(
                    post.avatarUrl,
                    post.authorName,
                    size = if (compact) 36.dp else 44.dp,
                    sharedKey = if (copy) null else post.id
                )

                NameRow(post, unread, Modifier.weight(1f))
            }

            // A read post's text (point 77), as Infinity's onBindViewHolder (AGPL-3.0, this part stays under it):
            // https://github.com/Docile-Alligator/Infinity-For-Reddit/blob/master/app/src/main/java/ml/docilealligator/infinityforreddit/adapters/PostRecyclerViewAdapter.java#L678-L690
            // `if (mHandleReadPost && post.isRead()) titleTextView.setTextColor(mReadPostTitleColor)`: here the theme's
            // onSurfaceVariant on the text, as Frontr's PostCard sets it on its title and body
            // (https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#PostCard);
            // the name line, the media and the counts keep their colours. An X post has no title: its text is the body.
            // not ported: setItemViewBackgroundColor (the card's ground stays the zone's), mDisplaySubredditName's icon
            // load through Glide (the card's Avatar draws the author's picture already), getItem and currentPosition (a
            // list row); Frontr's title, spoiler hider and onOpenUser (X's posts have none of them here).
            val readPostTitleColor = if (read) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified
            // The content takes the whole width of the card, under the header.
            if (post.text.isNotBlank()) {
                // The hashtags and cashtags in the link colour, as the post's page draws them.
                val tagColor = MaterialTheme.colorScheme.primary
                // In Search the typed words are marked instead, as Frontr's PostCard draws its body with
                // rememberMarkedText(body, marks) (MarkedText.kt).
                // The text's first strong letter sets its direction (point 80), as a TextView's firstStrong does:
                // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#Content
                // Unspecified resolves to the layout's Ltr (TextStyle.kt resolveTextDirection). The whole width lets
                // the paragraph's Start put a short Arabic line on the right, as a match_parent TextView does.
                // A long text folded (requests.md point 82; a note tweet comes whole through NoteTweetText.kt, so an X
                // post can run far past a screen), as Magisk's module card folds its description (GPL-3.0, this part
                // stays under it): `maxLines = if (expanded) Int.MAX_VALUE else 3` in a box of animateContentSize, a tap
                // toggling `expanded = !expanded`.
                // https://github.com/topjohnwu/Magisk/blob/70d233cae2f0/app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleScreen.kt#L286-L365
                // The limit is Bluesky's feed's (MAX_POST_LINES, 25 lines), the spring the theme's motion scheme.
                // The action shows only once the text overflows, as Thunderbird's BannerInlineItem shows its Learn
                // more from onSupportingTextOverflow (Apache-2.0); open, Show less folds it back.
                // https://github.com/thunderbird/thunderbird-android/blob/main/feature/notification/api/src/androidMain/kotlin/net/thunderbird/feature/notification/api/ui/BannerInlineNotificationListHost.kt#BannerInlineItem
                // not ported: BannerInlineItem (its overflow flag and its conditional action are taken here, inline)
                // not ported: Thunderbird's banner actions and test tags; Magisk's Card, its Switch, infoAlpha,
                // strikeThrough, the notice and the version line (ModuleItem's own rows)
                var lineCount by remember(post.text) { mutableIntStateOf(0) }
                var hasSupportingTextOverflowed by remember(post.text) { mutableStateOf(false) }
                val showMore = limitLines && showsMoreAction(expanded, lineCount, hasSupportingTextOverflowed)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (marks.isBlank()) remember(post.text, tagColor) { colourHashtags(post.text, tagColor) }
                        else rememberMarkedText(post.text, marks),
                        color = readPostTitleColor,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        overflow = TextOverflow.Clip,
                        maxLines = if (expanded || !limitLines) Int.MAX_VALUE else MAX_POST_LINES,
                        onTextLayout = {
                            lineCount = it.lineCount
                            hasSupportingTextOverflowed = it.hasVisualOverflow
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (showMore) {
                        QuietButton(onClick = { if (!copy) expanded = !expanded }) {
                            Text(if (expanded) "Show less" else "Show more")
                        }
                    }
                }
            }

            ContentHider(markUi, testID = if (copy) null else "mark-${post.id}") {
                if (post.media.isNotEmpty()) {
                    MediaBlock(post = post, onDownload = onDownload, onOpen = onOpenMedia)
                }
            }

            // Nitter's order: poll, link card, quote, then the note.
            post.poll?.let { PollBlock(it) }

            post.card?.let { card ->
                // While the mark is not read the card keeps its words and loses its picture.
                LinkCardBlock(card = if (markUi != null) card.copy(imageUrl = null) else card, onClick = { card.url?.let(onOpenLink) })
            }

            post.quoted?.let { quote -> MarkedQuote(quote, onClick = { onOpenLink(quote.permalink) }) }

            post.note?.let { NoteBlock(it, maxLines = 6) }

            if (showStats) post.stats?.let { StatsRow(it) }
        }
    }
    }
    Box(modifier) {
        // The tracker sits on the zone itself, after the padding, so its bounds are the zone HoldMenu lifts.
        zone(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = if (compact) 3.dp else 5.dp)
                .then(actions.tracker),
            // TalkBack says "Read" in the card's state, as the text's colour shows it.
            Modifier
                .combinedClickable(onClick = { tap.tick(); onClick() }, onLongClick = actions::open)
                .then(if (read) Modifier.semantics { stateDescription = "Read" } else Modifier),
            false
        )
        PostActionsOverlay(actions) {
            CompositionLocalProvider(LocalInlinePlaying provides null) { zone(Modifier.fillMaxWidth(), Modifier, true) }
        }
    }
}

@Composable
internal fun Avatar(
    url: String?,
    name: String,
    size: Dp = 44.dp,
    /** Post id when this avatar should fly to the opened post, null otherwise. */
    sharedKey: String? = null
) {
    val shape = if (LocalDisplayPrefs.current.squareAvatars) RoundedCornerShape(size * 0.22f) else CircleShape
    // Ported from https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ListTokens.kt#ItemLeadingAvatarColor
    // through https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#Avatar
    // A letter disc takes Material's avatar roles (ItemLeadingAvatarColor primaryContainer, ItemLeadingAvatarLabelColor
    // onPrimaryContainer), so it stands out on a card where a neutral disc was lost (requests.md point 82, Frontr's 73).
    // Under a picture the disc stays neutral, so a transparent icon is not tinted by the accent.
    // not ported: ItemLeadingAvatarLabelFont (the letter keeps titleMedium sized from the tile, see below),
    // ItemLeadingAvatarShape (the shape follows the square avatars setting), ItemLeadingAvatarSize (callers give theirs).
    val itemLeadingAvatarColor = if (url != null) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primaryContainer
    val itemLeadingAvatarLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
    Box(
        modifier = Modifier
            .size(size)
            .let { if (sharedKey != null) it.sharedPostElement("avatar-$sharedKey") else it }
            .clip(shape)
            .background(itemLeadingAvatarColor),
        contentAlignment = Alignment.Center
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size)
            )
        } else {
            // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#Avatar
            // The letter's size comes from the tile, never from the font scale (point 78): LetterTileDrawable's
            // textSize = letter_to_tile_ratio (67 %, Contacts' res/values/dimens.xml) * the tile's smaller side,
            // https://android.googlesource.com/platform/packages/apps/Contacts/+/refs/heads/main/src/com/android/contacts/lettertiles/LetterTileDrawable.java#draw
            // so at 200 % text the letter stays inside its circle. Here the dp are given back as sp by dividing by the
            // font scale. not ported: drawLetterTile's centring on the glyph's exact bounds (sRect.exactCenterY), the
            // line box centres the letter; avatarLetter (Reddit's "r/" and "u/" prefixes, X names have none).
            val letter = (size.value * 0.67f / LocalDensity.current.fontScale).sp
            val mLetter = name.take(1).uppercase()
            Text(
                mLetter,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = letter, lineHeight = letter),
                color = itemLeadingAvatarLabelColor
            )
        }
    }
}

@Composable
private fun NameRow(post: Post, unread: Boolean, modifier: Modifier = Modifier) {
    // Ported from PostDetailScreen.kt's PostBody header (https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/post/PostDetailScreen.kt#PostBody)
    // and this file's former NameRow: the name on the first line, @handle and time under it.
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A name from the network takes its own direction (point 80, TextDirection.kt#Content as the body).
            Text(
                post.authorName.ifBlank { "@${post.authorHandle}" },
                style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            // Nitter's marks after the name: the verified circle (verifiedIcon) then the lock of a
            // protected account (linkUser).
            VerifiedIcon(post, Modifier.padding(start = 4.dp))
            if (post.isProtected) {
                Icon(
                    MtgaIcons.Lock,
                    contentDescription = "Protected account",
                    modifier = Modifier.padding(start = 4.dp).size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // Arrived since the last visit and not yet scrolled past. The dot sits on
            // the line it marks, centred on it, as Fossify Messages' unread_count_badge (https://github.com/FossifyOrg/Messages/blob/main/app/src/main/res/layout/item_conversation.xml).
            NewDot(unread, Modifier.padding(start = 8.dp))
        }
        // Handle and time joined with a comma, as AOSP Dialer's CallLogEntryText.java (https://android.googlesource.com/platform/packages/apps/Dialer/+/refs/heads/main/java/com/android/dialer/calllogutils/CallLogEntryText.java).
        // Without a name the first line already shows the handle, so only the time stays.
        // An edited post says so after the time, where Nitter writes "Last edited" (renderTweet).
        val time = getShortTime(post.publishedAtMillis).let { if (post.edited) "$it, edited" else it }
        // A long handle never cuts the time, as Bluesky's PostMeta lays it: the handle takes what is left and is cut on
        // one line, the time keeps its width and never wraps.
        // https://raw.githubusercontent.com/bluesky-social/social-app/main/src/view/com/util/PostMeta.tsx#PostMeta
        // not ported: PostMeta's display name, verification badge, moderation and label handling, its avatar and its
        // profile-hover and tap handlers, its accessibility hint.
        val metaStyle = MaterialTheme.typography.bodyMedium
        val metaColor = MaterialTheme.colorScheme.onSurfaceVariant
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (post.authorName.isBlank()) {
                Text(time, style = metaStyle, color = metaColor, maxLines = 1, softWrap = false)
            } else {
                // The handle takes its own direction (point 81, as Frontr's NameRow and Yid's): its first strong letter is
                // the handle's, so it reads "@name" in a right-to-left layout too, never "name@". The time after it is the
                // app's own words and keeps the layout's direction.
                // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#Content
                Text(
                    "@${post.authorHandle}",
                    style = metaStyle.copy(textDirection = TextDirection.Content),
                    color = metaColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                // The comma starts the time, outside the clipped handle, which cut its tail (point 77, Frontr's
                // point 62), as Frontr's NameRow sets ", $time" after "u/$author":
                // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#NameRow
                // not ported: NameRow's exactTouch, commentUser and onOpenUser (the whole header opens the profile here,
                // requests.md point 68), relatedHandle's "u/" line (X names the author by its handle).
                Text(", $time", style = metaStyle, color = metaColor, maxLines = 1, softWrap = false)
            }
        }
    }
}

// AGPL-3.0, ported from Nitter, verifiedIcon: when the user's verifiedType is not none, a circle
// (icon "circle", verified-icon-circle) with the check over it (icon "ok", verified-icon-check),
// both titled "Verified <lower> account", where lower is the type's name in lower case. The three
// types differ by colour only: blue is primary, business tertiary, government onSurfaceVariant.
// https://github.com/zedeus/nitter/blob/master/src/views/renderutils.nim#verifiedIcon
// The circle is drawn as this file's Avatar draws its round box: a size, a background in a
// CircleShape, the content centred.
// https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/ui/component/PostCard.kt#Avatar
// not ported: the CSS of verified-icon (its sizes and the page colours), icon's span markup, Avatar's
// picture, its initial and its shared element key.
@Composable
private fun VerifiedIcon(user: Post, modifier: Modifier = Modifier) = VerifiedIcon(user.verified, modifier)

// The type overload: a profile's header draws the mark from the type alone, at its own [size] (the check is 3/4 of it).
@Composable
internal fun VerifiedIcon(verified: VerifiedType, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    if (verified == VerifiedType.NONE) return
    val lower = verified.name.lowercase()
    val (circle, check) = when (verified) {
        VerifiedType.BUSINESS -> MaterialTheme.colorScheme.tertiary to MaterialTheme.colorScheme.onTertiary
        VerifiedType.GOVERNMENT -> MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surface
        else -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
    }
    Box(
        modifier = modifier.size(size).background(circle, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(MtgaIcons.CheckRounded, contentDescription = "Verified $lower account", modifier = Modifier.size(size * 0.75f), tint = check)
    }
}

@Composable
internal fun ContextLine(text: String, icon: ImageVector? = null) {
    // On the post's page it stands on the bare ground: the ink read over the halos.
    val ink = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let {
            Icon(
                it,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = ink
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = ink
        )
    }
}

/** Stands in for a picture or video that waits for a tap on mobile data. */
@Composable
private fun HeldMedia(type: MediaType, modifier: Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            if (type == MediaType.PHOTO) MtgaIcons.Download else MtgaIcons.Play,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            // The kind alone; the tap's action is named for TalkBack by the clickable's onClickLabel ("Load").
            when (type) {
                MediaType.PHOTO -> "Photo"
                MediaType.GIF -> "GIF"
                MediaType.VIDEO -> "Video"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "On mobile data",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun MediaBlock(post: Post, onDownload: (MediaItem) -> Unit, onOpen: (Int) -> Unit) {
    // Compact trades some picture for a list that moves faster.
    val compact = LocalDisplayPrefs.current.compact
    val hold = rememberMediaPolicy().hold
    // Only the first video or GIF of the post chosen by the list plays inline.
    val inlineIndex = if (LocalInlinePlaying.current == post.id) {
        post.media.indexOfFirst { it.type != MediaType.PHOTO }
    } else {
        -1
    }
    // The pictures of a post apart by SMS's TileGap (PersonActions.kt), as the saved media grid.
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        post.media.forEachIndexed { index, item ->
            // Wi-Fi only on a metered network: nothing is fetched until the
            // reader taps. One tap loads the preview, the next opens it.
            var revealed by remember(item.previewUrl) { mutableStateOf(false) }
            val waiting = hold && !revealed
            // The picture's own ratio, from 3:4 tall to 2:1 wide, 16:9 when the source gave no
            // size (Nitter, RSS); compact keeps its 2:1.
            val sized = (item.width ?: 0) > 0 && (item.height ?: 0) > 0
            val ratio = when {
                compact -> 2f
                sized -> largestAspectRatio(listOf(item)).coerceIn(3f / 4f, 2f)
                else -> 16f / 9f
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShapeDefaults.Medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClickLabel = if (waiting) "Load" else null) { if (waiting) revealed = true else onOpen(index) }
            ) {
                if (waiting) {
                    HeldMedia(item.type, Modifier.fillMaxWidth().aspectRatio(ratio))
                } else {
                    // A saved copy wins over the network, which is the whole
                    // point of saving it.
                    val source = rememberMediaSource(post.id, index, item)
                    AsyncImage(
                        model = source.preview,
                        // The author's description for TalkBack, never drawn: Nitter's genImg alt.
                        contentDescription = item.altText ?: "Photo".takeIf { item.type == MediaType.PHOTO },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(ratio)
                    )
                    if (index == inlineIndex) {
                        InlineVideo(
                            url = source.playback,
                            onClick = { onOpen(index) },
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }

                if (item.type != MediaType.PHOTO) {
                    Text(
                        item.durationLabel ?: if (item.type == MediaType.GIF) "GIF" else "Video",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .background(
                                MaterialTheme.colorScheme.surface,
                                ShapeDefaults.ExtraSmall
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                val tap = rememberHaptics()
                IconButton(
                    onClick = {
                        // The file will land somewhere the reader cannot see,
                        // so the phone says it has been asked for.
                        tap.done()
                        onDownload(item)
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(MaterialTheme.colorScheme.surface, CircleShape)
                        .size(32.dp)
                ) {
                    Icon(
                        MtgaIcons.Download,
                        contentDescription = "Save to Downloads",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun QuoteBlock(
    handle: String,
    name: String,
    text: String,
    onClick: () -> Unit,
    note: CommunityNote? = null,
    media: List<MediaItem> = emptyList(),
    /** The tombstone's text when the quoted post is gone: nothing else is drawn. */
    unavailable: String? = null,
    /** Drawn in the media's place while the quoted post's mark is not read ([media] then empty). */
    mediaPane: (@Composable () -> Unit)? = null
) {
    val tap = rememberHaptics()
    // AGPL-3.0, ported from Nitter, renderQuote: a quote that is not available is drawn as
    // its unavailable text alone, with no link of its own here (nothing to open).
    // https://github.com/zedeus/nitter/blob/master/src/views/tweet.nim#renderQuote
    // A quote of a post X marks sensitive is drawn the same way, its words "Hidden post" (MarkedQuote).
    if (unavailable != null) {
        Surface(
            shape = ShapeDefaults.Large,
            color = MaterialTheme.colorScheme.innerZone,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                unavailable.ifBlank { "This post is unavailable" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            )
        }
        return
    }
    Surface(
        onClick = { tap.tick(); onClick() },
        shape = ShapeDefaults.Large,
        color = MaterialTheme.colorScheme.innerZone,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PostMeta(handle = handle, displayName = name)
            if (text.isNotBlank()) {
                // The quoted text takes its own direction on the quote's width (point 80, TextDirection.kt#Content).
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            // renderQuote: `if quote.media.len > 0: renderQuoteMedia`, after the text.
            // Each mediaItem is drawn as MTGA's own MediaBlock draws one of a post's, which is
            // where this code comes from (the same media policy, Coil and corners): Wi-Fi only
            // holds the thumb until a tap, then a tap opens the quoted post as the quote does.
            // Nitter's renderPhotoAttachment draws a thumb as a still-image link and
            // renderVideoAttachment its poster with the overlay-duration over it.
            // https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/ui/component/PostCard.kt#L279-L350
            // https://github.com/zedeus/nitter/blob/master/src/views/tweet.nim#renderPhotoAttachment
            // Equal widths, a lone picture at its own ratio (3:4 to 2:1, 16:9 unknown), a row's
            // ratio 4 over the count.
            // not ported: the download button, the inline video and the saved copy of
            // MediaBlock (a quote's media are not saved, its video plays in its own post),
            // named and the webp thumbs, altText, video-download of Nitter.
            mediaPane?.invoke()
            val hold = rememberMediaPolicy().hold
            if (media.isNotEmpty()) renderQuoteMedia(media) { photo, count ->
                var revealed by remember(photo.previewUrl) { mutableStateOf(false) }
                val waiting = hold && !revealed
                val ratio = when {
                    count > 1 -> 4f / count
                    (photo.width ?: 0) > 0 && (photo.height ?: 0) > 0 ->
                        largestAspectRatio(listOf(photo)).coerceIn(3f / 4f, 2f)
                    else -> 16f / 9f
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(ShapeDefaults.Medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClickLabel = if (waiting) "Load" else null) { if (waiting) revealed = true else { tap.tick(); onClick() } }
                ) {
                    if (waiting && count > 1) {
                        // A tile of a row is too small for HeldMedia's three lines: its icon only.
                        Box(Modifier.fillMaxWidth().aspectRatio(ratio), contentAlignment = Alignment.Center) {
                            Icon(
                                if (photo.type == MediaType.PHOTO) MtgaIcons.Download else MtgaIcons.Play,
                                contentDescription = when (photo.type) {
                                    MediaType.PHOTO -> "Photo"
                                    MediaType.GIF -> "GIF"
                                    MediaType.VIDEO -> "Video"
                                },
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (waiting) {
                        HeldMedia(photo.type, Modifier.fillMaxWidth().aspectRatio(ratio))
                    } else {
                        AsyncImage(
                            model = photo.previewUrl,
                            contentDescription = photo.altText ?: "Photo".takeIf { photo.type == MediaType.PHOTO },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(ratio)
                        )
                    }
                    if (photo.type != MediaType.PHOTO) {
                        Text(
                            photo.durationLabel ?: if (photo.type == MediaType.GIF) "GIF" else "Video",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                                .background(
                                    MaterialTheme.colorScheme.surface,
                                    ShapeDefaults.ExtraSmall
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            note?.let { NoteBlock(it, maxLines = 3) }
        }
    }
}

// The quote's header as Bluesky's PostMeta lays out a post's author (point 81): the display name and the handle are two
// Texts in a row (a.flex_row, a.align_end), so each takes the direction of its own first strong letter: an Arabic name
// reads from the right and "@handle" stays whole beside it, where one Text "name  @handle" turned the whole line right
// to left. The name is measured first and never shrinks (a.flex_shrink_0) up to 70 % of the row (maxWidth: '70%'), the
// handle takes the rest and shrinks first (flexShrink: 10), each on one line (numberOfLines={1}) with an ellipsis.
// PostMeta writes the handle as the display name when there is none (author.displayName || author.handle), then the
// handle again; here a blank name shows the handle alone. NON_BREAKING_SPACE before the handle becomes a start padding,
// which turns with the layout's direction (a space inside a left-to-right handle would sit on its far side in a
// right-to-left layout).
// https://github.com/bluesky-social/social-app/blob/main/src/view/com/util/PostMeta.tsx#PostMeta
// https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#Content
// In Compose, the row is the card's NameRow as Frontr writes it (a Text then the one that shrinks, weight(1f, fill =
// false), each maxLines = 1 with TextOverflow.Ellipsis, the style copied with its textDirection), and the 70 % is read
// from the incoming constraints as androidx's sample reads maxHeight inside BoxWithConstraints.
// https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#NameRow
// https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation-layout/samples/src/main/java/androidx/compose/foundation/layout/samples/BoxWithConstraintsSample.kt#BoxWithConstraintsSample
// The style stays the quote's own (labelLarge in onSurfaceVariant, smaller than the card's): PostMeta's text_md,
// font_semi_bold and t.atoms.text are what the card's own NameRow draws for its author.
// not ported: onBeforePressAuthor (the whole quote is one tap that opens it, no profile cache to warm), onBeforePressPost
// (same), PreviewableUserAvatar (showAvatar: the quote draws no face), ProfileBadges (a quote carries no verified type),
// TimeElapsed (a quote carries no date), forceLTR (bidi.ts wraps the name in U+202A and U+202C, each Text takes
// TextDirection.Content instead), sanitizeDisplayName (no moderation labels on X), sanitizeHandle (the handle comes
// plain), ProfileHoverCard (no hover on a phone), MaybeLinkText (linkDisabled: not a link of its own), memo (Compose
// skips an unchanged call itself)
// not ported: Ltr, Rtl, ContentOrLtr, ContentOrRtl, Unspecified, valueOf, isSpecified, takeOrElse (the app needs Content
// only; Compose resolves the rest itself)
// not ported: NameRow (this file has its own, only its row of two Texts is taken), BoxWithConstraintsSample (its boxes;
// only maxHeight read inside BoxWithConstraints is taken, as maxWidth)
@Composable
private fun PostMeta(handle: String, displayName: String, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Content)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    if (displayName.isBlank()) {
        Text("@$handle", style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
        return
    }
    BoxWithConstraints(modifier) {
        val maxNameWidth = maxWidth * 0.7f
        // a.align_end meets the two on their baseline: an Arabic name's font is taller than the Latin handle's, so their
        // bottoms would leave the handle lower than the name.
        Row {
            Text(
                displayName,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline().widthIn(max = maxNameWidth)
            )
            Text(
                "@$handle",
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline().weight(1f, fill = false).padding(start = 4.dp)
            )
        }
    }
}

/** The marks read and kept (SensitiveChecks), for the cards; null in a picture drawn without the app: every mark unread. */
val LocalSensitiveChecks = staticCompositionLocalOf<SensitiveChecks?> { null }

/** The mark SensitiveChecks knows for [id]: true, false, or null while none is read. */
@Composable
internal fun rememberKnownMark(id: String?): Boolean? {
    val checks = LocalSensitiveChecks.current ?: return null
    val marks by checks.marks.collectAsState()
    return when (id?.let(marks::get)) {
        SensitiveChecks.Check.SENSITIVE -> true
        SensitiveChecks.Check.CLEAR -> false
        else -> null
    }
}

/**
 * What hides a post's media while its mark is read: null when nothing [waits]. While composed it asks SensitiveChecks
 * for [id]'s mark (the card is on screen or about to be) and lets go when it leaves.
 */
@Composable
internal fun rememberMarkUI(id: String?, waits: Boolean): ModerationUI? {
    if (!waits) return null
    val checks = LocalSensitiveChecks.current
    if (id != null && checks != null) {
        DisposableEffect(checks, id) {
            checks.want(id)
            onDispose { checks.release(id) }
        }
    }
    val state = checks?.marks?.collectAsState()?.value?.get(id)
    // A quote without an id has no mark to ask: it is not checked, and says so without Try again.
    val failed = id == null || state == SensitiveChecks.Check.FAILED
    return ModerationUI(
        blurs = listOf(if (failed) "Couldn't check" else "Checking"),
        running = !failed,
        onRetry = if (failed && id != null && checks != null) ({ checks.retry(id) }) else null
    )
}

// Ported from https://github.com/bluesky-social/social-app/blob/main/src/components/moderation/ContentHider.tsx#ContentHider
// as Frontr's PostCard ports it (github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#ContentHider):
// ContentHider draws its children as they are when modui has no blur, else ContentHiderActive, whose children are not
// composed, so nothing of them is requested. Here every blur is noOverride: no Show, the pane gives way only when the
// mark is read false; read true the card itself is gone. The pane is drawn as EmptyZone draws its centred column: the
// words in the theme's colour, the kit's LoadingMark beside them while the mark is read, the kit's BoldButton under
// them when it could not be. No ground: nothing on it is a tap but the button.
// not ported: ignoreMute, isJustAMute (muted words fold a post in FoldedPost), useLabelInfo, useGlobalLabelStrings, ModerationDetailsDialog, useModerationDetailsDialogControl, labelDefs, setOverride (nothing marked can be shown), activeStyle, gtMobile (the card sets the width)
/** What a hider is told, as Bluesky's ModerationUI: the names of its blurs, whether the mark is being read, and Try again. */
internal class ModerationUI(val blurs: List<String>, val running: Boolean = false, val onRetry: (() -> Unit)? = null, val noOverride: Boolean = true)

@Composable
internal fun ContentHider(
    modui: ModerationUI?,
    testID: String? = null,
    style: Modifier = Modifier,
    children: @Composable () -> Unit
) {
    val blur = modui?.blurs?.firstOrNull()
    if (blur == null) {
        children()
        return
    }
    ContentHiderActive(testID, modui, style)
}

@Composable
private fun ContentHiderActive(testID: String?, modui: ModerationUI, style: Modifier) {
    val t = MaterialTheme.colorScheme
    val labelName = modui.blurs.first()
    Column(
        modifier = style
            .then(if (testID != null) Modifier.testTag(testID) else Modifier)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (modui.running) LoadingMark(size = 20.dp)
            Text(
                labelName,
                style = MaterialTheme.typography.titleMedium,
                color = t.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        modui.onRetry?.let { onPress ->
            BoldButton(onClick = onPress) { Text("Try again") }
        }
    }
}

// Ported from https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/ui/component/PostCard.kt#QuoteBlock
// (the quote as the card calls it, every field handed on), with its own mark: a quote of a post X marks sensitive is
// drawn as Nitter's unavailable quote, its words "Hidden post"; a quote whose mark is not read keeps its text and has
// the mark's pane in its media's place.
// not ported: QuoteBlock (called as it is, above)
@Composable
internal fun MarkedQuote(quote: QuotedPost, onClick: () -> Unit) {
    val mark = quote.sensitive ?: rememberKnownMark(quote.quotedId)
    if (mark == true) {
        QuoteBlock(handle = "", name = "", text = "", onClick = {}, unavailable = "Hidden post")
        return
    }
    val quoteUi = rememberMarkUI(quote.quotedId, waits = mark == null && quote.unavailable == null && quote.media.isNotEmpty())
    QuoteBlock(
        handle = quote.handle,
        name = quote.name,
        text = quote.text,
        note = quote.note,
        media = if (quoteUi != null) emptyList() else quote.media,
        unavailable = quote.unavailable,
        mediaPane = quoteUi?.let { ui -> { ContentHider(ui) {} } },
        onClick = onClick
    )
}

/**
 * A community note, set apart from the post it qualifies. [text] replaces the
 * plain note text when the caller has made its links tappable. The block has
 * no click of its own, so a tap on it in a list still opens the post.
 */
@Composable
internal fun NoteBlock(note: CommunityNote, text: AnnotatedString? = null, maxLines: Int = Int.MAX_VALUE) {
    Surface(
        shape = ShapeDefaults.Large,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(MtgaIcons.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Community note", style = MaterialTheme.typography.labelLarge)
            }
            if (text != null) {
                Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            } else {
                Text(note.text, style = MaterialTheme.typography.bodyMedium, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * A link preview. Large cards put the picture on top, small ones beside the
 * text, as Nitter lays them out. The picture follows the media policy: on a
 * metered network with Wi-Fi only on, nothing is fetched until the reader
 * taps the placeholder, and a tap on the text still opens the link.
 */
@Composable
internal fun LinkCardBlock(card: LinkCard, onClick: () -> Unit) {
    val hold = rememberMediaPolicy().hold
    var revealed by remember(card.imageUrl) { mutableStateOf(false) }
    val image = card.imageUrl
    val waiting = hold && !revealed

    val tap = rememberHaptics()
    Surface(
        onClick = { tap.tick(); onClick() },
        shape = ShapeDefaults.Large,
        color = MaterialTheme.colorScheme.innerZone,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (card.large || image == null) {
            Column {
                if (image != null) {
                    val ratio = if (LocalDisplayPrefs.current.compact) 2.4f else 1.91f
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        if (waiting) {
                            HeldCardImage(Modifier.matchParentSize().clickable(onClickLabel = "Load") { revealed = true })
                        } else {
                            AsyncImage(
                                model = image,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                        if (card.isArticle) ArticleBadge(Modifier.align(Alignment.BottomStart).padding(8.dp))
                    }
                }
                LinkCardText(card, Modifier.padding(12.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(84.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    if (waiting) {
                        HeldCardImage(Modifier.matchParentSize().clickable(onClickLabel = "Load") { revealed = true }, short = true)
                    } else {
                        AsyncImage(
                            model = image,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }
                LinkCardText(card, Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun LinkCardText(card: LinkCard, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // A link to a site's home has the host for its title too: the host is then said once, as the title (requests.md
        // point 82), as Frontr's LinkCardText.
        // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#LinkCardText
        card.destination?.takeIf { it != card.title }?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (card.isArticle && card.imageUrl == null) {
            ArticleBadge(Modifier)
        }
        // The page's title and text take their own direction on the card's width (point 80, TextDirection.kt#Content).
        Text(
            card.title,
            style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        card.description?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun HeldCardImage(modifier: Modifier, short: Boolean = false) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            MtgaIcons.Download,
            contentDescription = "Preview",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        if (!short) {
            Text(
                "Preview",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ArticleBadge(modifier: Modifier) {
    Text(
        "Article",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, ShapeDefaults.ExtraSmall)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/**
 * A poll, read only. Each choice is a bar filled to its share, the leading
 * one in the accent colour. Voting needs an account, so there is nothing to tap.
 */
@Composable
internal fun PollBlock(poll: Poll) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        poll.options.forEach { option ->
            val fill = if (option.leader) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(ShapeDefaults.Small)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            ) {
                // The fill sits in its own box: under matchParentSize the width
                // is fixed, and a fraction would be clamped back to full width.
                Box(Modifier.matchParentSize()) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(option.percent / 100f)
                            .background(fill)
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (option.leader) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (option.leader) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${option.percent}%",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (option.leader) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (option.leader) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }
        }
        pollInfo(poll)?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

internal fun pollInfo(poll: Poll): String? {
    val votes = poll.votes?.let { if (it == 1L) "1 vote" else "%,d votes".format(it) }
    // Joined with a comma, as AOSP Dialer's CallLogEntryText.java joinSecondaryTextComponents (https://android.googlesource.com/platform/packages/apps/Dialer/+/refs/heads/main/java/com/android/dialer/calllogutils/CallLogEntryText.java).
    return listOfNotNull(votes, poll.status).joinToString(", ").ifBlank { null }
}

@Composable
internal fun StatsRow(stats: com.mtga.app.core.model.PostStats) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.padding(top = 2.dp)
    ) {
        stats.replies?.let { Stat(MtgaIcons.Comment, it) }
        stats.reposts?.let { Stat(MtgaIcons.Repost, it) }
        stats.likes?.let { Stat(MtgaIcons.Heart, it) }
    }
}

@Composable
private fun Stat(icon: androidx.compose.ui.graphics.vector.ImageVector, value: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            compactCount(value),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// AGPL-3.0, ported from Nitter, renderTweet: the "Replying to" line is drawn only when
// `tweet.reply.len > 1 or tweet.reply[0] != tweet.user.username or pinned`, so a thread
// of the author's own carries no line. The post holds one reply name (relatedHandle,
// the first that is not the author's when there are several), and "Pinned" wins above
// the reply branch.
// https://github.com/zedeus/nitter/blob/master/src/views/tweet.nim#renderTweet
// not ported: index == 0 / afterTweet (thread position, MTGA draws each post alone),
// renderHeader's retweet and pinned header (the repost and pin lines below), the
// rest of renderTweet (PostCard's body draws text, card, media, poll, quote, note, stats).
internal fun Post.contextLine(): String? {
    val tweet = this
    val reply = tweet.relatedHandle
    val username = tweet.authorHandle
    val pinned = tweet.isPinned
    return when {
        pinned -> "Pinned"
        tweet.kind == PostKind.REPOST -> reply?.let { "Reposted by $it" } ?: "Repost"
        tweet.kind == PostKind.REPLY && reply != null && reply.equals(username, ignoreCase = true) -> null
        tweet.kind == PostKind.REPLY -> reply?.let { "Replying to @$it" } ?: "Reply"
        else -> null
    }
}

// Counts as the system writes them short: 1.2K, 12K, 1M, in the device's language.
// Squawker (MIT) holds `numberFormat = NumberFormat.compact(locale: ...)` and calls
// numberFormat.format(count) for replies, reposts and likes; Android's
// CompactDecimalFormat with CompactStyle.SHORT is its counterpart. Under 1000 the count
// is written as it is and the formatter is not touched; [numberFormat] is a parameter so
// a JVM test can stand in for ICU, which the JVM does not have.
// https://github.com/j-fbriere/squawker/blob/master/lib/tweet/tweet.dart#L384
// not ported: numberLocaleFor and Intl.getCurrentLocale (Dart intl locale fix-ups,
// Locale.getDefault() needs none).
internal fun compactCount(
    value: Int,
    numberFormat: (Long) -> String = { count ->
        CompactDecimalFormat.getInstance(Locale.getDefault(), CompactDecimalFormat.CompactStyle.SHORT)
            .format(count)
    }
): String = if (value < 1_000) value.toString() else numberFormat(value.toLong())

// The time on a post's name line, as Nitter writes it: another year "6 Nov 2025", at
// least a day "Nov 6", then "5h", "12m", "30s" and "now". Month names come from the
// device locale (DateTimeFormatter's default format locale).
// AGPL-3.0, ported from Nitter:
// https://github.com/zedeus/nitter/blob/master/src/formatters.nim#getShortTime
// getShortTime(tweet), its one line wrapper, is the Long overload below.
// The default now reads System.currentTimeMillis, as relativeTime does, so tests with a fixed clock see it.
internal fun getShortTime(time: ZonedDateTime, now: ZonedDateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(System.currentTimeMillis()), ZoneId.systemDefault())): String {
    if (time.year == 0) return ""
    val since = Duration.between(time, now)
    val result: String

    if (now.year != time.year) {
        result = time.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
    } else if (since.toDays() >= 1) {
        result = time.format(DateTimeFormatter.ofPattern("MMM d"))
    } else if (since.toHours() >= 1) {
        result = "${since.toHours()}h"
    } else if (since.toMinutes() >= 1) {
        result = "${since.toMinutes()}m"
    } else if (since.seconds > 1) {
        result = "${since.seconds}s"
    } else {
        result = "now"
    }
    return result
}

// AGPL-3.0, ported from Nitter: getShortTime(tweet) hands the post's own time to
// getShortTime, here its epoch millis. https://github.com/zedeus/nitter/blob/master/src/formatters.nim#getShortTime
internal fun getShortTime(millis: Long): String =
    if (millis <= 0L) "" else getShortTime(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** Compact relative time. Absolute weeks take over past a week. */
internal fun relativeTime(millis: Long): String {
    if (millis <= 0L) return ""
    val delta = System.currentTimeMillis() - millis
    if (delta < 0) return "now"

    val minutes = TimeUnit.MILLISECONDS.toMinutes(delta)
    val hours = TimeUnit.MILLISECONDS.toHours(delta)
    val days = TimeUnit.MILLISECONDS.toDays(delta)

    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        hours < 24 -> "${hours}h"
        days < 7 -> "${days}d"
        else -> "${days / 7}w"
    }
}

/** Bluesky's MAX_POST_LINES: a feed's card shows at most this many lines of a post's text before Show more. */
// https://github.com/bluesky-social/social-app/blob/main/src/lib/constants.ts#MAX_POST_LINES
// through https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#MAX_POST_LINES
// not ported: FEEDBACK_FORM_URL, GIF_KLIPY_FEATURED, GIF_KLIPY_SEARCH (Bluesky's own services)
// not ported: IS_PROD_SERVICE, IS_TEST_USER (Bluesky's own accounts)
// not ported: LINK_FAVICON_PROXY, LINK_META_PROXY (Bluesky's own proxies)
// not ported: PROD_DEFAULT_FEED, STAGING_DEFAULT_FEED (Bluesky's own feeds)
const val MAX_POST_LINES = 25

/**
 * Whether a card's text carries its action: folded ([expanded] false, Magisk's flag, GPL-3.0) only when the text
 * overflows its [MAX_POST_LINES], as Thunderbird's BannerInlineItem shows Learn more only once
 * hasSupportingTextOverflowed (Show more); opened, while the whole text is longer than the limit (Show less).
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#showsMoreAction
 * https://github.com/topjohnwu/Magisk/blob/70d233cae2f0/app/apk/src/main/java/com/topjohnwu/magisk/ui/module/ModuleScreen.kt#L286-L365
 * https://github.com/thunderbird/thunderbird-android/blob/main/feature/notification/api/src/androidMain/kotlin/net/thunderbird/feature/notification/api/ui/BannerInlineNotificationListHost.kt#BannerInlineItem
 * not ported: BannerInlineItem (its banner, actions and test tags; only its overflow test is taken)
 */
internal fun showsMoreAction(expanded: Boolean, lineCount: Int, hasSupportingTextOverflowed: Boolean): Boolean =
    if (expanded) lineCount > MAX_POST_LINES else hasSupportingTextOverflowed

// Squawker (MIT), TweetMedia: largestAspectRatio is the media's sizes.large.w over
// sizes.large.h, the largest of them (reduce(math.max)), `?? 1` for a missing side. Only
// called for a media whose size is known: MediaBlock keeps its 16:9 for the others.
// https://github.com/j-fbriere/squawker/blob/master/lib/tweet/_media.dart#L143
internal fun largestAspectRatio(media: List<MediaItem>): Float =
    media.map { e -> (e.width ?: 1).toFloat() / (e.height ?: 1) }.reduce { a, b -> Math.max(a, b) }

// AGPL-3.0, ported from Nitter, renderQuoteMedia: `tdiv(class="quote-media-container"):
// renderMedia(quote.media, prefs, path)`, the quote's media in a container of their own.
// https://github.com/zedeus/nitter/blob/master/src/views/tweet.nim#renderQuoteMedia
// not ported: prefs and path (the media policy is read where each mediaItem is drawn, by the
// caller, in QuoteBlock).
@Composable
internal fun renderQuoteMedia(media: List<MediaItem>, renderItem: @Composable RowScope.(MediaItem, Int) -> Unit) {
    Box { renderMedia(media, renderItem) }
}

// AGPL-3.0, ported from Nitter, renderMedia: nothing for an empty list, else the media in
// groups (a row each, gallery-row) and every mediaItem drawn by its kind. Here one row of up
// to four, equal widths, ten dp apart (the visual the user validated).
// https://github.com/zedeus/nitter/blob/master/src/views/tweet.nim#renderMedia
// not ported: the groups of two for three or more media (distribute(2)), the margin between
// groups and mixed-row (a single row), the single video or gif drawn by renderVideo and
// renderGif (a tile like the others), bigThumb, prefs and path.
@Composable
private fun renderMedia(media: List<MediaItem>, renderItem: @Composable RowScope.(MediaItem, Int) -> Unit) {
    if (media.isEmpty()) return
    val groups = if (media.size < 3) listOf(media) else listOf(media.take(4))
    for (mediaGroup in groups) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (mediaItem in mediaGroup) renderItem(mediaItem, media.size)
        }
    }
}
