package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.theme.NuvioTheme

/** What the bottom panel is showing. */
internal enum class PanelMode { LIVE, CATCHUP, SHIFT }

/**
 * Which part of the bar to draw. TiviMate style: OK and Up show the channel and the show alone
 * ([ALL] with no buttons); Down shows the playback controls ([CONTROLS]): over a dark fade at the
 * bottom, the show on one line, the progress bar across the screen, then where you are, the
 * playback buttons in the middle and the other buttons on the right.
 */
internal enum class PanelPart { ALL, CONTROLS }

/**
 * The panel's controls, in the order the highlight moves through them. The bar itself only has
 * the timeline, back to the start, back 30, play/pause, forward 30 and the gear; the rest are
 * kept for the keys that still name them, and live in the gear panel.
 */
internal enum class PanelControl { TIMELINE, RESTART, BACK, PLAY, FORWARD, LIVE, CC, AUDIO, SIZE, SLEEP, GAME, PIN, BELL, BACKUPS, SPORTS, AMBIANCE, MORE }

/** Timeline: everything in wall-clock milliseconds. */
internal data class PanelTimeline(
    val startMs: Long,
    val endMs: Long,
    val positionMs: Long,
    /** Where "live" is on the line (pause and rewind), or null. */
    val liveMs: Long? = null,
    /** The recorded stretch ends here (pause and rewind; in catch-up, how far is saved or loaded), or null. */
    val recordedUntilMs: Long? = null,
    val leftLabel: String,
    val rightLabel: String,
    val status: String,
    val statusLive: Boolean = false,
    /**
     * What you can seek to without waiting (saved on the box, the pause buffer, or loaded ahead),
     * same clock as [startMs]..[endMs]: the part behind where you are is shown in its own colour.
     */
    val cached: LongRange? = null,
    /** Commercial breaks found in a recording (start to end, same clock as the rest), marked on the bar. */
    val breaks: List<Pair<Long, Long>> = emptyList()
)

/**
 * The colour of the cache behind where you are: a soft sage green, or a soft lavender when the
 * accent is itself green (the bar in the controls is filled in the accent colour).
 */
internal fun cachedColor(accent: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    val greenLike = hsv[1] > 0.25f && hsv[0] in 80f..175f
    return if (greenLike) Color(0xFFA99BD1) else Color(0xFF8DB79A)
}

/**
 * The part of the cache behind where you are, drawn over the bar (under the dot and the live
 * line): going back there plays at once. Ahead stays as it was (the lighter part).
 */
@Composable
private fun androidx.compose.foundation.layout.BoxWithConstraintsScope.CachedStretch(
    t: PanelTimeline, frac: (Long) -> Float, line: Dp, corner: Dp, color: Color
) {
    val r = t.cached ?: return
    val w = maxWidth
    val a = frac(r.first); val b = frac(minOf(r.last, t.positionMs))
    if (b > a) Box(
        Modifier.align(Alignment.CenterStart).offset(x = w * a).width((w * (b - a)).coerceAtLeast(1.dp)).height(line)
            .clip(RoundedCornerShape(corner)).background(color)
    )
}

/** Commercial breaks found in a recording, marked over the bar (the played part too). */
@Composable
private fun androidx.compose.foundation.layout.BoxWithConstraintsScope.CommercialBreakMarks(
    t: PanelTimeline, frac: (Long) -> Float, line: Dp, color: Color
) {
    val w = maxWidth
    t.breaks.forEach { (from, to) ->
        val x = w * frac(from)
        Box(
            Modifier.align(Alignment.CenterStart).offset(x = x).width((w * frac(to) - x).coerceAtLeast(2.dp))
                .height(line).background(color)
        )
    }
}

private val COMMERCIAL_BREAK_AMBER = Color(0xFFFFC107)

/** The parts of the bar you can switch off (⚙ → Play bar layout). Saved by these names. */
internal object BarPart {
    const val POSTER = "poster"
    const val CHANNEL = "channel"
    const val GROUP = "group"
    const val TAGS = "tags"
    const val DESCRIPTION = "description"
    const val PROGRESS = "progress"
    const val CLOCK = "clock"
    const val NEXT = "next"
    const val RECENT = "recent"
    const val BELL = "bell"

    /** In the order the toggles show, with what each is called there. */
    val ALL: List<Triple<String, String, String?>> = listOf(
        Triple(POSTER, "Poster", null),
        Triple(CHANNEL, "Channel name & logo", null),
        Triple(GROUP, "Group name", "On the bar and in the backups lists"),
        Triple(TAGS, "Tags", "Live, quality, sound, catch-up"),
        Triple(DESCRIPTION, "Description", null),
        Triple(PROGRESS, "Progress bar", "Always shown while paused"),
        Triple(CLOCK, "Clock", null),
        Triple(NEXT, "Up next", null),
        Triple(RECENT, "Quick channels tab", "The tab under the bar (▼ opens it)"),
        Triple(BELL, "Bell", "Follow the show, or put the movie on your Calendar")
    )

    fun parse(raw: String): Set<String> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** Parts that start switched off: they're saved as "+name" once switched on (so older saved layouts keep them off). */
    private val OFF_BY_DEFAULT = setOf(GROUP)

    /** The parts that are off for this saved layout (use this, not [parse], for the full-screen bar). */
    fun hiddenOf(raw: String): Set<String> {
        val saved = parse(raw)
        return saved.filterNot { it.startsWith("+") }.toSet() + OFF_BY_DEFAULT.filter { "+$it" !in saved }
    }

    /** The saved layout after switching [part] on or off. */
    fun toggled(raw: String, part: String): String {
        val cur = parse(raw)
        val key = if (part in OFF_BY_DEFAULT) "+$part" else part
        return join(if (key in cur) cur - key else cur + key)
    }
    fun join(set: Set<String>): String = set.sorted().joinToString(",")
}

/**
 * Which controls the bar offers: back 30 / forward 30 only where you can skip, back to the start
 * where there's a beginning to go back to ([restart]: a replay, or a catch-up channel), and the gear.
 * [liveSeek]: live on a catch-up channel, which can skip back through catch-up (so the bar moves even live).
 * [live]: a replay, which can go back to the channel live (a "Live" button beside the gear).
 * [game]: a live game on the channel, whose game panel (live table, events, stats) the bar opens.
 */
internal fun panelControls(mode: PanelMode, paused: Boolean, canSkip: Boolean, bell: Boolean = false, pin: Boolean = false, backups: Boolean = false, sports: Boolean = false, restart: Boolean = false, liveSeek: Boolean = false, live: Boolean = false, ambiance: Boolean = false, game: Boolean = false): List<PanelControl> = buildList {
    val transport = mode != PanelMode.LIVE || paused || liveSeek
    // The timeline itself can be grabbed (Up from the buttons) and moved with ◀ / ▶.
    if (transport && canSkip) add(PanelControl.TIMELINE)
    // Back to the start: first on the left, like a player's ⏮.
    if (restart) add(PanelControl.RESTART)
    if (transport && canSkip) add(PanelControl.BACK)
    add(PanelControl.PLAY)
    if (transport && canSkip) add(PanelControl.FORWARD)
    // Sports: the game panel over the video (live table, events, stats), only while a live game is on.
    if (game) add(PanelControl.GAME)
    // Sports: pin the live game's score to the corner.
    if (pin) add(PanelControl.PIN)
    // The Calendar's bell, beside the gear.
    if (bell) add(PanelControl.BELL)
    // Other copies of this channel (same name, any quality or playlist), right before the gear.
    if (backups) add(PanelControl.BACKUPS)
    if (sports) add(PanelControl.SPORTS)
    // Home Assistant: the Cinéma ambiance, on or off now (once lights are chosen).
    if (ambiance) add(PanelControl.AMBIANCE)
    // A replay: back to the channel live, right before the gear (it was only in the gear panel).
    if (live) add(PanelControl.LIVE)
    add(PanelControl.MORE)
}

/** The glass behind the bar and the gear panel: the theme's background, see-through. */
@Composable
internal fun glassColor(level: String): Color {
    val base = NuvioTheme.colors.Background
    return base.copy(alpha = when (level) { "solid" -> 0.97f; "darker" -> 0.86f; else -> 0.74f })
}

/** The info bar above the guide: "Standard" is exactly as dark as the guide's own tiles. */
@Composable
internal fun guideInfoGlass(level: String): Color {
    return GuideColors.infoGlass(NuvioTheme.colors, level)
}

internal val GLASS_SHAPE = RoundedCornerShape(22.dp)

/** A glass panel: rounded, see-through, with a faint edge (the bar, the gear panel). */
internal fun Modifier.glass(
    color: Color,
    shape: androidx.compose.ui.graphics.Shape = GLASS_SHAPE,
    /** false: same look, but things inside may reach past the edge (the seek picture over the bar). */
    clipContent: Boolean = true,
): Modifier =
    (if (clipContent) this.clip(shape) else this)
        .background(Brush.verticalGradient(listOf(color.copy(alpha = (color.alpha - 0.06f).coerceAtLeast(0f)), color)), shape)
        .border(1.dp, Color.White.copy(alpha = 0.12f), shape)

/**
 * The full-screen player's bar: a floating glass card at the bottom. Poster (or the channel's
 * logo), the channel line with its tags, the title, the description, then ⟲30 · ⏯ · 30⟳, the
 * progress bar and ⚙ on one line; the clock and what's next on the right.
 *  - compact ([full] = false): changing channels and channel surfing (no buttons);
 *  - full (OK, or paused): the buttons too, and the Recent row underneath.
 * Parts in [hidden] are left out and the rest closes up (⚙ → Play bar layout).
 */
@Composable
internal fun LiveTvPlayerPanel(
    channel: LiveChannel,
    mode: PanelMode,
    full: Boolean,
    title: String,
    meta: String,
    description: String?,
    poster: String?,
    showPosters: Boolean,
    timeline: PanelTimeline?,
    paused: Boolean,
    controls: List<PanelControl>,
    focused: PanelControl?,
    captionsOn: Boolean,
    audioLabel: String,
    sizeLabel: String,
    sleepLabel: String?,
    clock: String,
    resolution: String?,
    showNumber: Boolean,
    /** What's on next ("World Tonight") and when ("7:00 – 8:00 PM"), shown on the right. */
    nextTitle: String? = null,
    nextTime: String? = null,
    /** The channel offers catch-up (a tag beside the channel). */
    catchupAvailable: Boolean = false,
    /** The channels in the Channel Row's list that's showing, or null for no row. */
    recent: List<PanelRecent>? = null,
    /** The highlighted tile in the Channel Row: 0 TV Guide, 1… the channels, then Clear. */
    recentFocus: Int? = null,
    /** The row's Games list is showing (watching a game): its games, in place of channels. */
    games: List<PanelGame>? = null,
    hideScores: Boolean = false,
    use24h: Boolean = false,
    /** A Clear tile at the end of the row (Recently watched only). */
    recentClear: Boolean = true,
    /** The Channel Row's lists that are switched on (empty: no row). */
    rowLists: List<PanelRowTab> = emptyList(),
    /** The list the row is showing. */
    rowSelected: String? = null,
    /** The highlight is on the row's list buttons (Up from the channels). */
    rowPillsFocused: Boolean = false,
    /** The channel playing, marked "Watching" in the row. */
    playingKey: String? = null,
    /** Channel surfing: this is a channel you're looking at, not the one playing. */
    browsing: Boolean = false,
    modifier: Modifier = Modifier,
    /** The sound of what's playing, next to the picture size ("5.1", "DD+ 5.1", "STEREO"). */
    audioBadge: String? = null,
    /** How see-through the glass is: "standard", "darker" or "solid" (Live TV settings). */
    background: String = "standard",
    /** Parts switched off (see [BarPart]). */
    hidden: Set<String> = emptySet(),
    /** The Calendar's bell is on for what's playing. */
    bellOn: Boolean = false,
    /** The game on this channel is pinned to the corner (the pin button shows filled). */
    pinOn: Boolean = false,
    /** The Cinéma ambiance is running (its button shows filled). */
    ambianceOn: Boolean = false,
    /** Where the backup button is on screen (bounds in the window), so its list can open right above it. */
    onBackupsBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
    /** Opens the Sports games, streams and layout controls from the Now Playing bar. */
    onMultiview: () -> Unit = {},
    /** A replay's "Live" button: back to the channel live. */
    onLive: () -> Unit = {},
    /** TiviMate style: a flat dark card with no edges, softer chips and clock (same contents). */
    tivimate: Boolean = false,
    /** The whole bar, or only its playback controls (see [PanelPart]). */
    part: PanelPart = PanelPart.ALL,
    /** How many lines the description may take (default: 2 with the buttons, else 1). */
    descriptionLines: Int? = null,
) = androidx.compose.runtime.CompositionLocalProvider(LocalGuideTiviMate provides tivimate) {
    val colors = NuvioTheme.colors
    val accent = colors.Secondary
    fun on(part: String) = part !in hidden
    // Moving through a recording or a replay needs the bar, whatever the setting.
    val showProgress = timeline != null && (on(BarPart.PROGRESS) || mode != PanelMode.LIVE || paused)
    val showPoster = on(BarPart.POSTER) && showPosters
    val showChannel = on(BarPart.CHANNEL)
    val showTags = on(BarPart.TAGS)
    val groupName = channel.group.takeIf { on(BarPart.GROUP) && it.isNotBlank() }
    val showClock = on(BarPart.CLOCK) && clock.isNotEmpty()
    val showNext = on(BarPart.NEXT) && nextTitle != null && mode == PanelMode.LIVE
    val desc = description?.takeIf { it.isNotBlank() && on(BarPart.DESCRIPTION) }
    // The Channel Row: a small tab under the bar until Down opens it.
    val withRow = full && recent != null && rowLists.isNotEmpty() && on(BarPart.RECENT)
    val inRow = recentFocus != null || rowPillsFocused
    val rowOpen = withRow && inRow
    val selectedTab = rowLists.firstOrNull { it.id == rowSelected } ?: rowLists.firstOrNull()

    if (part == PanelPart.CONTROLS) ControlsBar(
        channel = channel, title = title, timeline = timeline, paused = paused, controls = controls,
        focused = focused?.takeIf { !inRow }, showNumber = showNumber, bellOn = bellOn, pinOn = pinOn, ambianceOn = ambianceOn,
        onBackupsBounds = onBackupsBounds, onMultiview = onMultiview, onLive = onLive,
        row = if (withRow && rowOpen && selectedTab != null) {
            {
                RowHeader(rowLists, selectedTab, rowPillsFocused)
                Spacer(Modifier.height(6.dp))
                RecentRow(recent.orEmpty(), recentFocus, recentClear, playingKey, showNumber)
            }
        } else null,
        modifier = modifier
    ) else Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 36.dp, end = 36.dp, bottom = 14.dp, top = 8.dp)
    ) {
      Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    // TiviMate: a flat dark card, no edge; how see-through it is follows the
                    // same setting as the glass card. Not trimmed at the edge either, so the seek
                    // picture can rise above the card.
                    if (tivimate) Modifier.background(TiviMateColors.Cell.copy(alpha = glassColor(background).alpha), RoundedCornerShape(16.dp))
                    else Modifier.glass(glassColor(background), clipContent = false)
                )
                // Equal on every side, so the poster (and everything else) sits in an evenly
                // framed card instead of a wider gap on one axis than the other.
                .padding(14.dp)
        ) {
            val density = LocalDensity.current
            var middleHeight by remember { mutableStateOf(0.dp) }
            // The playback controls and the progress bar, in the middle column.
            val controlsRow: @Composable () -> Unit = {
                // The seek hint sits above the bar, so the bar's row makes room for it.
                val seekHint = full && showProgress && timeline != null && PanelControl.TIMELINE in controls
                if (full || showProgress) {
                    Spacer(Modifier.height(if (seekHint) 22.dp else 6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (full) {
                            listOf(PanelControl.RESTART, PanelControl.BACK, PanelControl.PLAY, PanelControl.FORWARD).filter { it in controls }.forEach { c ->
                                RoundButton(
                                    icon = when (c) {
                                        PanelControl.RESTART -> Icons.Default.SkipPrevious
                                        PanelControl.BACK -> Icons.Default.Replay30
                                        PanelControl.FORWARD -> Icons.Default.Forward30
                                        else -> if (paused) Icons.Default.PlayArrow else Icons.Default.Pause
                                    },
                                    focused = focused == c && !inRow,
                                    big = c == PanelControl.PLAY
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        Box(Modifier.weight(1f)) {
                            when {
                                // The channel menu (OK): no time left, to leave room for its buttons.
                                showProgress && timeline != null -> GlassTimeline(timeline, grabbed = focused == PanelControl.TIMELINE, hint = seekHint, showStatus = !full)
                                // Progress bar off: the times, as words.
                                timeline != null -> LiveText(
                                    shownTimeLabel(timeline.leftLabel) + " – " + shownTimeLabel(timeline.rightLabel) + "  ·  " + timeline.status,
                                    size = 12.sp, color = colors.TextSecondary
                                )
                            }
                        }
                        if (full) {
                            Spacer(Modifier.width(10.dp))
                            // Sports: the game panel over the video (live table, events, stats).
                            if (PanelControl.GAME in controls) {
                                PillButton(Icons.Default.Leaderboard, "Game", focused = focused == PanelControl.GAME && !inRow)
                                Spacer(Modifier.width(8.dp))
                            }
                            if (PanelControl.PIN in controls) {
                                RoundButton(
                                    if (pinOn) Icons.Default.PushPin else Icons.Outlined.PushPin,
                                    focused = focused == PanelControl.PIN && !inRow, big = false
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            if (PanelControl.BELL in controls) {
                                RoundButton(
                                    if (bellOn) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                                    focused = focused == PanelControl.BELL && !inRow, big = false
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            if (PanelControl.BACKUPS in controls) {
                                Box(Modifier.onGloballyPositioned { onBackupsBounds(it.boundsInWindow()) }) {
                                    RoundButton(Icons.Default.FilterNone, focused = focused == PanelControl.BACKUPS && !inRow, big = false)
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                            if (PanelControl.SPORTS in controls) {
                                RoundButton(Icons.Default.GridView, focused = focused == PanelControl.SPORTS && !inRow, big = false)
                                Spacer(Modifier.width(8.dp))
                            }
                            if (PanelControl.AMBIANCE in controls) {
                                RoundButton(
                                    if (ambianceOn) Icons.Default.Theaters else Icons.Outlined.Theaters,
                                    focused = focused == PanelControl.AMBIANCE && !inRow, big = false
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            if (PanelControl.LIVE in controls) {
                                LiveButton(focused = focused == PanelControl.LIVE && !inRow, onClick = onLive)
                                Spacer(Modifier.width(8.dp))
                            }
                            RoundButton(Icons.Default.Settings, focused = focused == PanelControl.MORE && !inRow, big = false)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // ---- left: the poster, or the channel's logo on a tile
                if (showPoster) {
                    val shape = RoundedCornerShape(10.dp)
                    // As tall as the middle column, so the gap above and below it matches the one
                    // on its left (never smaller than before), and 2:3 like a poster.
                    val posterHeight = maxOf(76.dp, middleHeight)
                    Box(
                        Modifier.width(posterHeight * (52f / 76f)).height(posterHeight).clip(shape)
                            // TiviMate: the logo sits on the card itself (no tile, no edge).
                            .background(if (tivimate && poster.isNullOrBlank()) Color.Transparent else colors.BackgroundCard.copy(alpha = 0.85f))
                            .then(if (tivimate) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), shape)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!poster.isNullOrBlank()) LivePosterImage(poster, Modifier.fillMaxSize()) {
                            ChannelLogo(channel, maxOf(30.dp, posterHeight * 0.4f))
                        }
                        else ChannelLogo(channel, maxOf(30.dp, posterHeight * 0.4f))
                    }
                    Spacer(Modifier.width(14.dp))
                } else if (showChannel && !channel.logo.isNullOrBlank()) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(if (tivimate) Color.Transparent else Color.White.copy(alpha = 0.10f)),
                        contentAlignment = Alignment.Center
                    ) { ChannelLogo(channel, 34.dp) }
                    Spacer(Modifier.width(14.dp))
                }

                // ---- middle: channel line, title, description, the controls and progress
                // The guide's LIVE / NEW marks come off the title (NEW shows as a tag instead).
                val marks = remember(title) { titleMarks(title) }
                Column(Modifier.weight(1f).onSizeChanged { middleHeight = with(density) { it.height.toDp() } }) {
                    // The channel's line: number, name, group and the tags (live, quality, sound…).
                    val channelLine: @Composable () -> Unit = {
                        if (showChannel || showTags || groupName != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (showChannel) {
                                    if (showPoster && !poster.isNullOrBlank() && !channel.logo.isNullOrBlank()) {
                                        ChannelLogo(channel, 22.dp)
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    if (showNumber) {
                                        LiveText("${channel.number}", size = 13.sp, weight = FontWeight.Bold, color = colors.TextPrimary)
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    LiveText(channel.name, size = 13.sp, color = colors.TextSecondary, maxLines = 1, modifier = Modifier.widthIn(max = 320.dp))
                                    Spacer(Modifier.width(10.dp))
                                }
                                // The channel's group (e.g. "US | Sports"): a small tag, cut short if it's long.
                                if (groupName != null) {
                                    LiveText(
                                        groupName,
                                        size = 10.sp, weight = FontWeight.Bold, color = Color.White.copy(alpha = 0.9f), maxLines = 1,
                                        modifier = Modifier.widthIn(max = 200.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                }
                                if (showTags) {
                                    when (mode) {
                                        PanelMode.LIVE -> LiveTag("● LIVE", LIVE_RED, Color.White)
                                        PanelMode.CATCHUP -> LiveTag("CATCH-UP", accent, colors.OnSecondary)
                                        PanelMode.SHIFT -> LiveTag(timeline?.status?.uppercase() ?: "PAUSED LIVE", Color.White.copy(alpha = 0.22f), Color.White)
                                    }
                                    // The score first, so a long line of chips can't push it off the bar.
                                    if (mode == PanelMode.LIVE) com.nuvio.tv.livetv.sports.SportsScoreTag(channel.key)
                                    // A first showing: the guide's NEW mark as a tag, not left in the title.
                                    if (marks.isNew && mode == PanelMode.LIVE) { Spacer(Modifier.width(6.dp)); GlassChip("NEW") }
                                    resolution?.let { Spacer(Modifier.width(6.dp)); GlassChip(it.uppercase()) }
                                    audioBadge?.let { Spacer(Modifier.width(6.dp)); GlassChip(it) }
                                    if (catchupAvailable && mode == PanelMode.LIVE) { Spacer(Modifier.width(6.dp)); GlassChip("CATCH-UP") }
                                }
                            }
                        }
                    }
                    val hasChannelLine = showChannel || showTags || groupName != null
                    val titleText: @Composable () -> Unit = {
                        LiveText(marks.title, size = 20.sp, weight = if (tivimate) FontWeight.Bold else FontWeight.ExtraBold, maxLines = 1, marquee = true, color = colors.TextPrimary)
                    }
                    val line = listOfNotNull(meta.takeIf { it.isNotBlank() }, desc).joinToString("  ·  ")
                    val descText: @Composable () -> Unit = {
                        if (on(BarPart.DESCRIPTION) && (line.isNotEmpty() || browsing)) {
                            Spacer(Modifier.height(2.dp))
                            ScrollingDescription(line.ifEmpty { " " }, size = 14.sp, color = colors.TextSecondary, maxLines = descriptionLines ?: if (full) 2 else 1)
                        }
                    }
                    // TiviMate's order, in the banner (▲) and the channel menu (OK) alike: the title, the
                    // channel's line, the progress (with the menu's buttons), the description, then
                    // what's next (Up next, can be switched off).
                    titleText()
                    if (hasChannelLine) { Spacer(Modifier.height(3.dp)); channelLine() }
                    controlsRow()
                    descText()
                    if (showNext) {
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            nextTime?.let {
                                LiveText(it, size = 13.sp, color = colors.TextTertiary)
                                Spacer(Modifier.width(10.dp))
                            }
                            LiveText(nextTitle!!, size = 13.sp, weight = FontWeight.Medium, color = colors.TextPrimary, maxLines = 1)
                        }
                    }
                }

                // ---- right: the clock (what's next is a line under the description)
                if (showClock) {
                    Spacer(Modifier.width(14.dp))
                    if (!tivimate) Box(Modifier.width(1.dp).height(60.dp).background(Color.White.copy(alpha = 0.10f)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.widthIn(min = 70.dp, max = 110.dp)) {
                        // TiviMate: a lighter, grey clock.
                        LiveText(clock, size = 19.sp, weight = if (tivimate) FontWeight.Normal else FontWeight.ExtraBold, color = if (tivimate) colors.TextSecondary else colors.TextPrimary)
                    }
                }
            }
            if (rowOpen && selectedTab != null) {
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
                Spacer(Modifier.height(8.dp))
                RowHeader(rowLists, selectedTab, rowPillsFocused)
                Spacer(Modifier.height(6.dp))
                if (games != null && selectedTab.kind == PanelRowTab.Kind.GAMES) GamesRow(games, recentFocus, hideScores, use24h)
                else RecentRow(recent.orEmpty(), recentFocus, recentClear, playingKey, showNumber)
            }
        }
        if (withRow && !rowOpen && selectedTab != null) {
            val isGames = selectedTab.kind == PanelRowTab.Kind.GAMES
            RowTab(selectedTab, if (isGames) games.orEmpty().size else recent.orEmpty().size, rowLists.size, rowLists.indexOf(selectedTab), background)
        }
      }
    }
}

/**
 * The playback controls (▼, or paused), like a TV's own player: no card, a dark fade from the
 * bottom of the picture. The channel's logo and the show (its times and title), the progress bar
 * across the screen, then where you are on the left, ⏮ ⏪ ⏯ ⏩ in the middle and the other
 * buttons (Live, pin, bell, backups, Multiview, ⚙) on the right. The Channel Row opens under them.
 */
@Composable
private fun ControlsBar(
    channel: LiveChannel,
    title: String,
    timeline: PanelTimeline?,
    paused: Boolean,
    controls: List<PanelControl>,
    focused: PanelControl?,
    showNumber: Boolean,
    bellOn: Boolean,
    pinOn: Boolean,
    ambianceOn: Boolean,
    onBackupsBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    onMultiview: () -> Unit,
    onLive: () -> Unit,
    row: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    val colors = NuvioTheme.colors
    val canSeek = PanelControl.TIMELINE in controls
    val grabbed = focused == PanelControl.TIMELINE
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.9f))))
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, top = 64.dp, bottom = 18.dp)) {
            // ---- the show: the channel's logo, its name, the show's times and title
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!channel.logo.isNullOrBlank()) {
                    ChannelLogo(channel, 34.dp)
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    LiveText(
                        (if (showNumber) "${channel.number}  " else "") + channel.name,
                        size = 12.sp, color = colors.TextSecondary, maxLines = 1
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        timeline?.let {
                            LiveText(it.leftLabel.removePrefix("From ") + " — " + it.rightLabel.removePrefix("Live "), size = 14.sp, color = colors.TextSecondary)
                            Spacer(Modifier.width(12.dp))
                        }
                        LiveText(title, size = 15.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary, maxLines = 1, marquee = true)
                    }
                }
                // What the remote does with the progress bar.
                if (canSeek && timeline != null) {
                    Spacer(Modifier.width(12.dp))
                    LiveText(
                        if (grabbed) "◀ ▶ seek · OK play/pause" else "▲ Up to seek",
                        size = 11.sp, color = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            // ---- the progress bar, across the screen
            timeline?.let { SeekLine(it, grabbed) }
            Spacer(Modifier.height(8.dp))
            // ---- where you are · the playback buttons · the others
            Box(Modifier.fillMaxWidth()) {
                timeline?.let { t ->
                    LiveText(
                        t.status, size = 14.sp, color = if (t.statusLive) LIVE_RED else colors.TextPrimary,
                        modifier = Modifier.align(Alignment.CenterStart).widthIn(max = 300.dp)
                    )
                }
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    listOf(PanelControl.RESTART, PanelControl.BACK, PanelControl.PLAY, PanelControl.FORWARD).filter { it in controls }.forEach { c ->
                        PlayerIconButton(
                            when (c) {
                                PanelControl.RESTART -> Icons.Default.SkipPrevious
                                PanelControl.BACK -> Icons.Default.FastRewind
                                PanelControl.FORWARD -> Icons.Default.FastForward
                                else -> if (paused) Icons.Default.PlayArrow else Icons.Default.Pause
                            },
                            focused = focused == c,
                            big = c == PanelControl.PLAY
                        )
                    }
                }
                Row(
                    Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (PanelControl.GAME in controls)
                        PlayerIconButton(Icons.Default.Leaderboard, focused = focused == PanelControl.GAME)
                    if (PanelControl.PIN in controls)
                        PlayerIconButton(if (pinOn) Icons.Default.PushPin else Icons.Outlined.PushPin, focused = focused == PanelControl.PIN)
                    if (PanelControl.BELL in controls)
                        PlayerIconButton(if (bellOn) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone, focused = focused == PanelControl.BELL)
                    if (PanelControl.BACKUPS in controls)
                        Box(Modifier.onGloballyPositioned { onBackupsBounds(it.boundsInWindow()) }) {
                            PlayerIconButton(Icons.Default.FilterNone, focused = focused == PanelControl.BACKUPS)
                        }
                    if (PanelControl.SPORTS in controls) PlayerIconButton(Icons.Default.GridView, focused = focused == PanelControl.SPORTS)
                    if (PanelControl.AMBIANCE in controls)
                        PlayerIconButton(if (ambianceOn) Icons.Default.Theaters else Icons.Outlined.Theaters, focused = focused == PanelControl.AMBIANCE)
                    if (PanelControl.LIVE in controls) LiveBadgeButton(focused = focused == PanelControl.LIVE, onClick = onLive)
                    PlayerIconButton(Icons.Default.Settings, focused = focused == PanelControl.MORE)
                }
            }
            if (row != null) {
                Spacer(Modifier.height(10.dp))
                row()
            }
        }
    }
}

/** A button on the controls: just the icon, or a white disc with the icon dark when highlighted. */
@Composable
private fun PlayerIconButton(icon: ImageVector, focused: Boolean, big: Boolean = false) {
    Box(
        Modifier
            .graphicsLayer { val s = if (focused) 1.08f else 1f; scaleX = s; scaleY = s }
            .size(if (big) 46.dp else 40.dp)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.Transparent),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, contentDescription = null,
            tint = if (focused) Color(0xFF111111) else Color.White.copy(alpha = if (big) 0.95f else 0.75f),
            modifier = Modifier.size(if (big) 28.dp else 24.dp)
        )
    }
}

/** A replay's way back to live on the controls: "LIVE" in a frame. */
@Composable
private fun LiveBadgeButton(focused: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(5.dp)
    LiveText(
        "LIVE", size = 12.sp, weight = FontWeight.Bold,
        color = if (focused) Color(0xFF111111) else Color.White.copy(alpha = 0.85f),
        modifier = Modifier
            .graphicsLayer { val s = if (focused) 1.08f else 1f; scaleX = s; scaleY = s }
            .clip(shape)
            .background(if (focused) Color.White else Color.Transparent)
            .border(1.5.dp, Color.White.copy(alpha = if (focused) 1f else 0.75f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

/**
 * The controls' progress bar: a thin line across the screen in the accent colour, how far you can
 * go without waiting a little lighter, a red line where live is, and a dot where you are (bigger
 * once grabbed, with the seek picture above it).
 */
@Composable
private fun SeekLine(t: PanelTimeline, grabbed: Boolean) {
    val accent = NuvioTheme.colors.Secondary
    val span = (t.endMs - t.startMs).coerceAtLeast(1L).toFloat()
    fun frac(ms: Long) = ((ms - t.startMs) / span).coerceIn(0f, 1f)
    BoxWithConstraints(Modifier.fillMaxWidth().height(16.dp)) {
        val w = maxWidth
        val line = if (grabbed) 5.dp else 4.dp
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(line).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.22f)))
        t.recordedUntilMs?.let { r ->
            Box(Modifier.align(Alignment.CenterStart).width(w * frac(r)).height(line).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.4f)))
        }
        Box(Modifier.align(Alignment.CenterStart).width(w * frac(t.positionMs)).height(line).clip(RoundedCornerShape(2.dp)).background(accent))
        CachedStretch(t, ::frac, line, 2.dp, cachedColor(accent))
        // Commercial breaks in a recording, in amber (the played part is already the accent colour).
        CommercialBreakMarks(t, ::frac, line, COMMERCIAL_BREAK_AMBER)
        t.liveMs?.let { l ->
            Box(Modifier.align(Alignment.CenterStart).offset(x = (w * frac(l)) - 1.dp).width(2.dp).fillMaxHeight().background(LIVE_RED))
        }
        val knob = if (grabbed) 16.dp else 10.dp
        Box(
            Modifier.align(Alignment.CenterStart).offset(x = (w * frac(t.positionMs)) - knob / 2).size(knob)
                .clip(CircleShape).background(if (grabbed) Color.White else Color.White.copy(alpha = 0.85f))
                .border(if (grabbed) 3.dp else 0.dp, accent.copy(alpha = 0.6f), CircleShape)
        )
        // Seek thumbnails (recordings, sports replays), or why there are none, while seeking.
        com.nuvio.tv.livetv.thumbs.LiveTvTimelineThumb(
            startMs = t.startMs, endMs = t.endMs, positionMs = t.positionMs, grabbed = grabbed,
            modifier = Modifier.align(Alignment.TopStart)
        )
    }
}

/** A small see-through tag (quality, sound, catch-up). */
@Composable
private fun GlassChip(text: String) {
    // TiviMate: solid light grey chips with dark text.
    val tivimate = LocalGuideTiviMate.current
    LiveText(
        text,
        size = 10.sp, weight = FontWeight.Bold, color = if (tivimate) TiviMateColors.Background else Color.White.copy(alpha = 0.9f),
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(if (tivimate) Color.White.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 1.dp)
    )
}

/** A replay's way back to the channel live: a red dot and "Live", like the live tag. */
@Composable
private fun LiveButton(focused: Boolean, onClick: () -> Unit) =
    NamedButton("Live", focused, onClick) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(LIVE_RED))
    }

/** A named entry beside the normal playback controls, with the same bar highlight. */
@Composable
private fun NamedButton(label: String, focused: Boolean, onClick: () -> Unit, leading: @Composable (tint: Color) -> Unit) {
    val shape = RoundedCornerShape(15.dp)
    val foreground = if (focused) Color(0xFF111111) else NuvioTheme.colors.TextPrimary
    Row(
        modifier = Modifier.height(29.dp).clip(shape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.10f))
            .then(
                // TiviMate: no edge around the button.
                if (LocalGuideTiviMate.current && !focused) Modifier
                else Modifier.border(if (focused) 2.dp else 1.dp, Color.White.copy(alpha = if (focused) 0.9f else 0.16f), shape)
            )
            .clickable(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leading(foreground)
        LiveText(label, size = 11.sp, weight = FontWeight.Bold, color = foreground)
    }
}

/** A small pill with an icon and a word (Game): white when highlighted. */
@Composable
private fun PillButton(icon: ImageVector, label: String, focused: Boolean, onClick: () -> Unit = {}) =
    NamedButton(label, focused, onClick) { tint -> Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp)) }

/** A round icon button on the bar: white when highlighted. */
@Composable
private fun RoundButton(icon: ImageVector, focused: Boolean, big: Boolean, contentDescription: String? = null) {
    val colors = NuvioTheme.colors
    val size: Dp = if (big) 32.dp else 27.dp
    Box(
        modifier = Modifier
            .graphicsLayer { val s = if (focused) 1.08f else 1f; scaleX = s; scaleY = s }
            .size(size)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = if (big) 0.18f else 0.10f))
            .border(if (focused) 3.dp else 0.dp, if (focused) Color.White.copy(alpha = 0.25f) else Color.Transparent, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription?.tr(), tint = if (focused) Color(0xFF111111) else colors.TextPrimary, modifier = Modifier.size(if (big) 18.dp else 15.dp))
    }
}

/** A timeline label as shown: its "From " / "Live " in the device's language (the label itself keeps the English, which [GlassTimeline] strips). */
private fun shownTimeLabel(label: String): String = when {
    label.startsWith("From ") -> "From ".tr() + label.removePrefix("From ")
    label.startsWith("Live ") -> "Live ".tr() + label.removePrefix("Live ")
    else -> label
}

/**
 * The progress bar: start, the bar, end · how long is left. While moving through a recording
 * or replay, a handle with the time you're at, and a red line where live is.
 */
@Composable
private fun GlassTimeline(t: PanelTimeline, grabbed: Boolean, hint: Boolean = false, showStatus: Boolean = true) {
    val colors = NuvioTheme.colors
    val span = (t.endMs - t.startMs).coerceAtLeast(1L).toFloat()
    fun frac(ms: Long) = ((ms - t.startMs) / span).coerceIn(0f, 1f)
    val left = t.leftLabel.removePrefix("From ")
    val right = t.rightLabel.removePrefix("Live ")
    // The dot also shows where the cached colour (behind you) stops.
    val scrubber = t.liveMs != null || grabbed || t.cached != null
    Row(verticalAlignment = Alignment.CenterVertically) {
        LiveText(left, size = 11.sp, color = colors.TextSecondary)
        Spacer(Modifier.width(10.dp))
        BoxWithConstraints(modifier = Modifier.weight(1f).height(20.dp)) {
            val w = maxWidth
            if (hint) {
                // What the remote does with the bar: Up to select it, then ◀ ▶ (and OK) once selected.
                LiveText(
                    if (grabbed) "◀ ▶ seek · OK play/pause" else "▲ Up to seek",
                    size = 11.sp, color = Color.White,
                    modifier = Modifier.align(Alignment.TopStart).offset(y = (-22).dp)
                        .wrapContentSize(unbounded = true)
                        .clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.18f)))
            t.recordedUntilMs?.let { r ->
                Box(Modifier.align(Alignment.CenterStart).width(w * frac(r)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.36f)))
            }
            Box(Modifier.align(Alignment.CenterStart).width(w * frac(t.positionMs)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White))
            CachedStretch(t, ::frac, 5.dp, 3.dp, cachedColor(NuvioTheme.colors.Secondary))
            // Commercial breaks, over the played part too, so you can see what's coming and what you skipped.
            CommercialBreakMarks(t, ::frac, 5.dp, colors.Secondary.copy(alpha = 0.9f))
            t.liveMs?.let { l ->
                Box(Modifier.align(Alignment.CenterStart).offset(x = (w * frac(l)) - 1.dp).width(2.dp).fillMaxHeight().background(LIVE_RED))
            }
            if (scrubber) {
                val knob = if (grabbed) 18.dp else 14.dp
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = (w * frac(t.positionMs)) - knob / 2).size(knob)
                        .clip(CircleShape).background(Color.White)
                        .border(if (grabbed) 4.dp else 0.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                )
            }
            // Seek thumbnails (recordings, sports replays), or why there are none, while seeking.
            com.nuvio.tv.livetv.thumbs.LiveTvTimelineThumb(
                startMs = t.startMs, endMs = t.endMs, positionMs = t.positionMs, grabbed = grabbed,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }
        Spacer(Modifier.width(10.dp))
        LiveText(right, size = 11.sp, color = if (t.liveMs != null) LIVE_RED else colors.TextSecondary)
        if (showStatus) {
            Spacer(Modifier.width(10.dp))
            LiveText(
                t.status,
                size = 11.sp,
                color = if (t.statusLive) LIVE_RED else colors.TextTertiary
            )
        }
    }
}

/** A channel in the info panel's Recent row: what's on now and how far into it. */
internal data class PanelRecent(
    val channel: LiveChannel,
    val title: String?,
    val progress: Float?
)

/** One of the Channel Row's lists, as its button shows it. */
internal data class PanelRowTab(val id: String, val title: String, val kind: Kind) {
    enum class Kind { RECENT, FAVORITES, GROUP, GAMES }
}

/** A game in the Channel Row's Games list (only while the channel is showing a game). */
internal data class PanelGame(val event: com.nuvio.tv.livetv.sports.SportsEvent, val watching: Boolean)

@Composable
private fun rowIcon(kind: PanelRowTab.Kind): ImageVector = when (kind) {
    PanelRowTab.Kind.RECENT -> Icons.Default.History
    PanelRowTab.Kind.FAVORITES -> Icons.Default.Star
    PanelRowTab.Kind.GROUP -> Icons.Outlined.Folder
    PanelRowTab.Kind.GAMES -> Icons.Default.EmojiEvents
}

/**
 * The tab hanging under the full bar while the Channel Row is closed: ⌄, the list's name and how
 * many channels it has, and a dot per list when there's more than one.
 */
@Composable
private fun RowTab(tab: PanelRowTab, count: Int, lists: Int, index: Int, background: String) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
    Row(
        Modifier
            .offset(y = (-1).dp)
            .clip(shape)
            .background(glassColor(background))
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            .padding(start = 12.dp, end = 14.dp, top = 3.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = colors.Secondary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Icon(rowIcon(tab.kind), contentDescription = null, tint = colors.TextSecondary, modifier = Modifier.size(11.dp))
        Spacer(Modifier.width(5.dp))
        LiveText(tab.title, size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary, modifier = Modifier.widthIn(max = 260.dp))
        LiveText(
            "  ·  " + if (tab.kind == PanelRowTab.Kind.GAMES) (if (count == 1) "1 game".tr() else LiveTvTexts.trf("{0} games", count))
            else if (count == 1) "1 channel".tr() else LiveTvTexts.trf("{0} channels", count),
            size = 11.sp, color = colors.TextTertiary
        )
        if (lists > 1) {
            Spacer(Modifier.width(8.dp))
            repeat(lists.coerceAtMost(8)) { i ->
                Box(
                    Modifier.padding(horizontal = 2.dp).size(4.dp).clip(CircleShape)
                        .background(if (i == index.coerceAtMost(7)) colors.Secondary else Color.White.copy(alpha = 0.28f))
                )
            }
        }
    }
}

/**
 * Above the open row: a button per list (Up from the channels, then ◀ ▶ switch list), or just the
 * list's name when there's only one; what the buttons do on the right.
 */
@Composable
private fun RowHeader(lists: List<PanelRowTab>, selected: PanelRowTab, pillsFocused: Boolean) {
    val colors = NuvioTheme.colors
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val sel = lists.indexOf(selected).coerceAtLeast(0)
    LaunchedEffect(sel) {
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        if (visible.none { it.index == sel }) state.animateScrollToItem(sel)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (lists.size == 1) {
            Icon(rowIcon(selected.kind), contentDescription = null, tint = colors.TextSecondary, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(6.dp))
            LiveText(selected.title, size = 12.sp, weight = FontWeight.Bold, color = colors.TextPrimary, modifier = Modifier.weight(1f))
        } else {
            androidx.compose.foundation.lazy.LazyRow(
                state = state,
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                userScrollEnabled = false
            ) {
                lists.forEach { t ->
                    item(key = t.id) {
                        val isSel = t.id == selected.id
                        val focused = isSel && pillsFocused
                        val shape = RoundedCornerShape(12.dp)
                        val cell = liveCellColors(focused, if (isSel) colors.Secondary.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f))
                        val fg = if (focused) focusedTextColor(true) else if (isSel) colors.TextPrimary else colors.TextSecondary
                        Row(
                            Modifier
                                .graphicsLayer { val sc = if (focused) 1.06f else 1f; scaleX = sc; scaleY = sc }
                                .height(24.dp)
                                .clip(shape)
                                .background(cell.background)
                                .border(
                                    if (focused || isSel) 2.dp else 1.dp,
                                    if (focused) cell.border else if (isSel) colors.Secondary else Color.White.copy(alpha = 0.10f),
                                    shape
                                )
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(rowIcon(t.kind), contentDescription = null, tint = fg, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(5.dp))
                            // A long name is cut short; highlighted, it scrolls.
                            LiveText(
                                t.title, size = 11.sp, weight = FontWeight.SemiBold, color = fg,
                                marquee = focused, modifier = Modifier.widthIn(max = 170.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        val games = selected.kind == PanelRowTab.Kind.GAMES
        val keys = if (pillsFocused) listOf("◀ ▶" to "switch list", "▼" to if (games) "games" else "channels", "BACK" to "close row")
        else listOfNotNull(
            if (lists.size > 1) "▲" to "pick a list" else null,
            if (lists.size > 1) "▼" to "next list" else null,
            "◀ ▶" to if (games) "games" else "channels",
            "OK" to if (games) "game info or pick a channel" else "watch",
            "BACK" to "close row"
        )
        keys.forEach { (k, what) ->
            LiveText(
                k, size = 9.sp, weight = FontWeight.Bold, color = colors.TextSecondary,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp)
            )
            Spacer(Modifier.width(4.dp))
            LiveText(what, size = 10.sp, color = colors.TextTertiary)
            Spacer(Modifier.width(10.dp))
        }
    }
}

/** TV Guide · the channels · Clear, scrolling to keep the highlight on screen. */
@Composable
private fun RecentRow(recent: List<PanelRecent>, focus: Int?, showClear: Boolean, playingKey: String?, showNumber: Boolean) {
    val colors = NuvioTheme.colors
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(focus, recent.size) {
        val f = focus ?: return@LaunchedEffect
        val info = state.layoutInfo
        val fully = info.visibleItemsInfo.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        val first = fully.firstOrNull()?.index ?: 0
        val last = fully.lastOrNull()?.index ?: 0
        when {
            fully.isEmpty() -> state.scrollToItem(f)
            f < first -> state.animateScrollToItem(f)
            f > last -> state.animateScrollToItem((f - (fully.size - 1).coerceAtLeast(0)).coerceAtLeast(0))
        }
    }
    androidx.compose.foundation.lazy.LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        userScrollEnabled = false
    ) {
        item(key = "guide") {
            val f = focus == 0
            val fg = focusedTextColor(f)
            RecentTile(focused = f, width = 64.dp) {
                Icon(Icons.Default.GridView, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.height(3.dp))
                LiveText("TV Guide", size = 10.sp, weight = FontWeight.SemiBold, color = fg)
            }
        }
        if (recent.isEmpty()) item(key = "empty") {
            Box(Modifier.height(TILE_H).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                LiveText("No channels here yet", size = 11.sp, color = colors.TextTertiary)
            }
        }
        recent.forEachIndexed { i, r ->
            item(key = "ch:" + r.channel.key) {
                val f = focus == i + 1
                val watching = r.channel.key == playingKey
                val fg = focusedTextColor(f)
                val fgDim = focusedSecondaryTextColor(f)
                RecentTile(
                    focused = f, width = 112.dp, progress = r.progress, dim = watching && !f,
                    corner = if (showNumber || watching) {
                        {
                            if (showNumber) LiveText("${r.channel.number}", size = 9.sp, weight = FontWeight.Bold, color = fgDim)
                            Spacer(Modifier.weight(1f))
                            if (watching) LiveText("WATCHING", size = 8.sp, weight = FontWeight.Bold, color = if (f) fg else LIVE_RED)
                        }
                    } else null
                ) {
                    if (!r.channel.logo.isNullOrBlank()) ChannelLogo(r.channel, 20.dp)
                    // No logo: the name (cut short; highlighted, it scrolls).
                    else LiveText(r.channel.name, size = 12.sp, weight = FontWeight.Bold, color = fg, marquee = f)
                    Spacer(Modifier.height(3.dp))
                    LiveText(r.title?.let { titleMarks(it).title } ?: r.channel.name, size = 10.sp, color = fgDim, marquee = f)
                }
            }
        }
        if (showClear) item(key = "clear") {
            val f = focus == recent.size + 1
            val fg = if (f) focusedTextColor(true) else colors.TextSecondary
            RecentTile(focused = f, width = 64.dp) {
                Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.height(3.dp))
                LiveText("Clear", size = 10.sp, weight = FontWeight.SemiBold, color = fg)
            }
        }
    }
}

private val TILE_H = 60.dp

/**
 * The Games list: TV Guide, then the games (the one you're watching first, marked), each with
 * both teams, the score (unless scores are hidden) and the clock or start time.
 */
@Composable
private fun GamesRow(games: List<PanelGame>, focus: Int?, hideScores: Boolean, use24h: Boolean) {
    val colors = NuvioTheme.colors
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(focus, games.size) {
        val f = focus ?: return@LaunchedEffect
        val info = state.layoutInfo
        val fully = info.visibleItemsInfo.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        val first = fully.firstOrNull()?.index ?: 0
        val last = fully.lastOrNull()?.index ?: 0
        when {
            fully.isEmpty() -> state.scrollToItem(f)
            f < first -> state.animateScrollToItem(f)
            f > last -> state.animateScrollToItem((f - (fully.size - 1).coerceAtLeast(0)).coerceAtLeast(0))
        }
    }
    androidx.compose.foundation.lazy.LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        userScrollEnabled = false
    ) {
        item(key = "guide") {
            val f = focus == 0
            val fg = focusedTextColor(f)
            RecentTile(focused = f, width = 64.dp) {
                Icon(Icons.Default.GridView, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.height(3.dp))
                LiveText("TV Guide", size = 10.sp, weight = FontWeight.SemiBold, color = fg)
            }
        }
        games.forEachIndexed { i, g ->
            item(key = "game:" + g.event.id) {
                val f = focus == i + 1
                val fg = focusedTextColor(f)
                val fgDim = focusedSecondaryTextColor(f)
                val ev = g.event
                val league = com.nuvio.tv.livetv.sports.SportsCatalog.league(ev.leagueId)
                val sides = ev.ordered(league?.sport ?: com.nuvio.tv.livetv.sports.Sport.OTHER)
                val live = ev.state == com.nuvio.tv.livetv.sports.GameState.LIVE
                val showScore = ev.hasScore && !hideScores && ev.state != com.nuvio.tv.livetv.sports.GameState.PRE
                RecentTile(
                    focused = f, width = 150.dp,
                    corner = {
                        LiveText(
                            (if (live) "● " else "") + com.nuvio.tv.livetv.sports.cornerStatus(ev, use24h, hideScores),
                            size = 8.sp, weight = FontWeight.Bold, color = if (f) fg else if (live) LIVE_RED else fgDim
                        )
                        Spacer(Modifier.weight(1f))
                        if (g.watching) LiveText("WATCHING", size = 8.sp, weight = FontWeight.Bold, color = if (f) fg else colors.Secondary)
                    }
                ) {
                    Spacer(Modifier.height(8.dp))
                    if (sides.size == 2) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.nuvio.tv.livetv.sports.TeamLogo(sides[0].team, 16.dp)
                            Spacer(Modifier.width(4.dp))
                            LiveText(sides[0].team.abbr.ifBlank { sides[0].team.name }, size = 11.sp, weight = FontWeight.Bold, color = fg)
                            LiveText(
                                if (showScore) "  ${sides[0].score.orEmpty()}–${sides[1].score.orEmpty()}  " else "  v  ",
                                size = 11.sp, weight = if (showScore) FontWeight.Black else FontWeight.Normal, color = if (showScore) fg else fgDim
                            )
                            LiveText(sides[1].team.abbr.ifBlank { sides[1].team.name }, size = 11.sp, weight = FontWeight.Bold, color = fg)
                            Spacer(Modifier.width(4.dp))
                            com.nuvio.tv.livetv.sports.TeamLogo(sides[1].team, 16.dp)
                        }
                    } else {
                        LiveText(ev.title, size = 11.sp, weight = FontWeight.Bold, color = fg, marquee = f)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentTile(
    focused: Boolean,
    width: Dp,
    progress: Float? = null,
    /** The channel playing: faded, so the others stand out. */
    dim: Boolean = false,
    /** A line along the top (the channel number, "WATCHING"). */
    corner: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(11.dp)
    // The app's own highlight (outline or solid, per the Highlight Style setting).
    val cell = liveCellColors(focused, Color.Black.copy(alpha = 0.45f))
    Box(
        modifier = Modifier
            .graphicsLayer { val s = if (focused) 1.06f else 1f; scaleX = s; scaleY = s; alpha = if (dim) 0.6f else 1f }
            .width(width)
            .height(TILE_H)
            .clip(shape)
            // Dark, not white-tinted: stays readable over bright video regardless of what's
            // behind the (translucent) bar, instead of relying on contrast with the picture.
            .background(cell.background)
            .border(if (focused) 2.dp else 1.dp, if (focused) cell.border else Color.White.copy(alpha = 0.12f), shape)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            content = content
        )
        corner?.let { c ->
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = c
            )
        }
        progress?.let { p ->
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp)
                    .background(colors.Secondary)
            )
        }
    }
}

/**
 * The Skip commercials pop-up over a recording (like YouTube's Skip ad): bottom right for the whole
 * break, white when highlighted (as the bar's buttons are) so OK skips straight away.
 */
@Composable
internal fun SkipCommercialsPopup(visible: Boolean, highlighted: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInHorizontally { it / 3 },
        exit = androidx.compose.animation.fadeOut()
    ) {
        val shape = RoundedCornerShape(12.dp)
        val foreground = if (highlighted) Color(0xFF111111) else Color.White
        Row(
            modifier = Modifier
                .graphicsLayer { val s = if (highlighted) 1.04f else 1f; scaleX = s; scaleY = s }
                .clip(shape)
                .background(if (highlighted) Color.White else Color.Black.copy(alpha = 0.62f))
                .border(if (highlighted) 2.dp else 1.dp, Color.White.copy(alpha = if (highlighted) 0.9f else 0.35f), shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiveText(
                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_skip_commercials),
                size = 16.sp, weight = FontWeight.Bold, color = foreground
            )
            Icon(Icons.Default.SkipNext, contentDescription = null, tint = foreground, modifier = Modifier.size(22.dp))
        }
    }
}
