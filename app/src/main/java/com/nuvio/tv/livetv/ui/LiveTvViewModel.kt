package com.nuvio.tv.livetv.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.LiveTvStatus
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.record.withRecordingGuideDetails
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.ZapMode
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Matches Nuvio's side-menu setting: classic drawer, modern floating panel, or modern with blur. */
enum class LiveMenuStyle { CLASSIC, MODERN, MODERN_BLUR }

/**
 * Counts each time the app is opened (MainActivity created fresh). Android TV usually keeps the
 * app running in the background after Back or Home, so "once per app launch" has to mean once
 * per open, not once per process.
 */
object LiveTvAppOpens {
    @Volatile var count = 0
}

/** In-memory session shared by the guide, the full-screen player and Live TV settings. */
@Singleton
class LiveTvSession @Inject constructor(repository: LiveTvRepository, prefs: LiveTvPreferences) {
    internal val guideFilters by lazy { GuideFilterSession(repository, prefs) }
    val currentGroupId = MutableStateFlow<String?>(null)
    /** The [LiveTvAppOpens.count] that "Start in Full Screen" last ran for. */
    var autoPlayedForOpen = -1
    /** Set when full screen opens, so Back to the guide returns to the channel, not the groups. */
    var returningFromFullscreen = false
    /** Overlay mode off: Left in full screen returns to the guide with the groups open. */
    var openGroupsOnReturn = false
    val collapsedPlaylists = MutableStateFlow<Set<String>>(emptySet())
    /** The saved folded playlists have been loaded into [collapsedPlaylists]. */
    var collapsedLoaded = false
    /** Sleep timer: when playback stops (null = off). Kept while the app is open. */
    val sleepAtMs = MutableStateFlow<Long?>(null)
    /** The "closed while starting" note has been shown (once per app launch). */
    var crashNoticeShown = false
}

data class LiveTvUiState(
    val groups: List<ChannelGroup> = emptyList(),
    val selectedGroupId: String = ChannelGroup.ALL,
    val channels: List<LiveChannel> = emptyList(),
    val allVisibleChannels: List<LiveChannel> = emptyList(),
    val stations: GuideStations? = null,
    val selectedRows: GuideStationRows? = null,
    val allRows: GuideStationRows? = null,
    val ungroupedChannels: List<LiveChannel> = channels,
    val hasSources: Boolean = true,
    val searchQuery: String = "",
    /** Non-special groups in the order shown, used when the user moves a group. */
    val orderableGroupIds: List<String> = emptyList(),
    val customGroups: List<ChannelGroup> = emptyList(),
    /** Where "back" and fallbacks go: All channels, or the first group when that's hidden. */
    val defaultGroupId: String = ChannelGroup.ALL
) {
    fun rowKey(key: String?, rows: GuideStationRows? = selectedRows): String? =
        if (key == null || stations == null) key else rows?.representative?.get(stations.station(key)) ?: key

    internal fun alternatives(key: String): List<LiveChannel> =
        stations?.let { selectedRows?.alternatives?.get(it.station(key)) }.orEmpty()

    /** The group to switch to so [channel] is in the list. */
    fun groupFor(channel: LiveChannel): String =
        if (groups.any { it.id == ChannelGroup.ALL }) ChannelGroup.ALL else channel.groupId
}

/** "Until I stop it" recordings still end after this long, so a forgotten one can't fill the drive. */
private const val UNTIL_STOPPED_MAX_MS = 12 * 60 * 60_000L

@HiltViewModel
class LiveTvViewModel @Inject constructor(
    private val repository: LiveTvRepository,
    private val prefs: LiveTvPreferences,
    val playback: LiveTvPlaybackController,
    private val session: LiveTvSession,
    private val channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    private val posterResolver: com.nuvio.tv.livetv.data.LiveTvPosterResolver,
    private val matcher247: com.nuvio.tv.livetv.data.LiveTv247Matcher,
    layoutPrefs: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    driveSync: com.nuvio.tv.livetv.sync.LiveTvDriveSync,
    val recorder: com.nuvio.tv.livetv.record.LiveTvRecorder,
    val scheduler: com.nuvio.tv.livetv.record.LiveTvRecordingScheduler,
    private val guideProbeProvider: javax.inject.Provider<com.nuvio.tv.livetv.sports.SportsProbeHost>,
    sportsRepository: com.nuvio.tv.livetv.sports.SportsRepository,
    private val hooks: com.nuvio.tv.livetv.player.LiveTvPlayerHooks,
    /** Home Assistant's Cinéma ambiance, for the player's button. */
    val ambiance: com.nuvio.tv.core.homeassistant.AmbianceEngine
) : ViewModel(), com.nuvio.tv.livetv.player.LiveTvPlayerHooks.Owner {

    init {
        // Google Drive sync (if connected): pick up a newer setup from another TV.
        driveSync.start()
    }


    /** Nuvio's side-menu appearance (Layout settings), so Live TV panels can match it. */
    val menuStyle: StateFlow<LiveMenuStyle> = combine(
        layoutPrefs.modernSidebarEnabled,
        layoutPrefs.modernSidebarBlurEnabled
    ) { modern, blur ->
        when {
            !modern -> LiveMenuStyle.CLASSIC
            blur && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S -> LiveMenuStyle.MODERN_BLUR
            else -> LiveMenuStyle.MODERN
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LiveMenuStyle.CLASSIC)

    /** True once the side-menu look has really been read (until then [menuStyle] is only a placeholder). */
    val menuStyleLoaded: StateFlow<Boolean> = combine(
        layoutPrefs.modernSidebarEnabled,
        layoutPrefs.modernSidebarBlurEnabled
    ) { _, _ -> true }.stateIn(viewModelScope, SharingStarted.Eagerly, false)


    /**
     * True once the saved settings have really been read. A separate flag, not a check on [settings]
     * itself: when every Live TV setting is still at its default, the saved settings equal the
     * placeholder, so [settings] never changes and the guide would wait forever (a black page).
     * Set on the same read that fills [settings], so the two always arrive together.
     */
    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded

    val settings: StateFlow<LiveTvSettings> = prefs.settings
        .onEach { _settingsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())

    val userState: StateFlow<LiveUserState> = prefs.userState
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveUserState())

    /** Picture shape per channel (see [com.nuvio.tv.livetv.player.PictureShape]). */
    val pictureShapes: StateFlow<Map<String, String>> = prefs.pictureShapes
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun pictureShapeOf(channelKey: String?): com.nuvio.tv.livetv.player.PictureShape =
        com.nuvio.tv.livetv.player.PictureShape.of(channelKey?.let { pictureShapes.value[it] })

    fun setPictureShape(channelKey: String, shape: com.nuvio.tv.livetv.player.PictureShape) {
        viewModelScope.launch { prefs.setPictureShape(channelKey, shape) }
    }

    val status: StateFlow<LiveTvStatus> = repository.status
    val playbackState: StateFlow<LivePlaybackState> = playback.state

    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now

    private val searchQuery = MutableStateFlow("")

    /**
     * Guide Time Offset: each channel's listings as last moved, by the original list. Declared
     * before [programs], whose first run can start while the rest is still being set up.
     */
    private val shiftedLists = java.util.IdentityHashMap<List<EpgProgram>, List<EpgProgram>>()
    private var shiftedBy = 0L

    /** Programs with the user's EPG time offset applied. */
    val programs: StateFlow<Map<String, List<EpgProgram>>> = combine(
        repository.programs,
        settings.map { it.epgOffsetMinutes }.distinctUntilChanged()
    ) { map, offset ->
        if (offset == 0) { shiftedLists.clear(); map } else {
            val shift = offset * 60_000L
            if (shift != shiftedBy) { shiftedLists.clear(); shiftedBy = shift }
            // Only channels whose listings changed are moved again: each update of the guide
            // (as the hours pass, scrolling ahead) used to copy every show of every channel, and
            // made every guide row redraw. Keyed by the list itself (same list = same listings).
            val next = java.util.IdentityHashMap<List<EpgProgram>, List<EpgProgram>>(map.size)
            val out = map.mapValues { (_, list) ->
                val moved = next[list] ?: shiftedLists[list] ?: list.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
                next[list] = moved
                moved
            }
            shiftedLists.clear()
            shiftedLists.putAll(next)
            out
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val eventChannels = repository.channels.map(::GuideEventChannels)
        .flowOn(Dispatchers.Default).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), replay = 1)

    private val channelNameSchedules = combine(
        eventChannels.map { it.slots }.distinctUntilChanged(),
        sportsRepository.known,
        sportsRepository.matches,
        prefs.playlists.map { list -> list.associate { it.id to it.lastUpdatedMs } }.distinctUntilChanged(),
        now,
    ) { slots, events, matches, updated, time ->
        EventGuidePrograms.infer(slots, events, matches, updated, time)
    }.distinctUntilChanged()

    private val guideListings = combine(
        programs,
        channelNameSchedules,
        userState.map { it.epgOverrides.keys }.distinctUntilChanged(),
    ) { listings, inferred, assigned ->
        listings to EventGuidePrograms.merge(listings, inferred, assigned)
    }

    private val hasSources: StateFlow<Boolean> = prefs.playlists.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /**
     * Channels with the user's renames and renumbering applied. Worked out once for the whole
     * app (guide, full screen and search share it) instead of once per screen.
     */
    val displayChannels: StateFlow<List<LiveChannel>> = channelStore.displayChannels
    private val channelKeyLookup = ChannelKeyLookup<LiveChannel> { it.key }

    internal val guideFilterSession = session.guideFilters
    internal val guideFilters = guideFilterSession.selection
    internal val guideFilterCoverage = guideFilterSession.coverage

    private val englishGuideSelected = guideFilters.map { it.language == "en" }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    internal val guidePresentation = englishGuideSelected.flatMapLatest { english ->
        if (english) {
            combine(guideListings, eventChannels.map { it.eventNames() }.distinctUntilChanged()) { (listings, inferred), names ->
                englishEventGuide(names, listings, inferred)
            }
        } else {
            guideListings.map { (_, inferred) -> GuidePresentation(programOverrides = inferred) }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), GuidePresentation())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val hiddenEventKeys = englishGuideSelected.flatMapLatest { english ->
        if (english) guidePresentation.map { it.hiddenEventKeys }.distinctUntilChanged() else flowOf(emptySet())
    }

    private val guideFilteredChannels = combine(
        displayChannels, repository.channels, guideFilters, guideFilterCoverage, hiddenEventKeys
    ) { shown, original, filter, coverage, hiddenEvents ->
        if (!filter.active) shown else {
            val allowed = original.asSequence().filter { channel ->
                (filter.language != "en" || channel.key !in hiddenEvents) &&
                    filter.matchesLanguage(channel.name, channel.group, channel.guideLanguage) &&
                    coverage.includes(channel.key, filter.listings)
            }.mapTo(HashSet()) { it.key }
            shown.filter { it.key in allowed }
        }
    }.flowOn(Dispatchers.Default)

    private val stationIndex = combine(repository.channels, prefs.playlists.map { list -> list.map { it.id } }.distinctUntilChanged(),
        settings.distinctUntilChanged { a, b -> a.groupDuplicateChannels == b.groupDuplicateChannels &&
            a.backupGroupBy == b.backupGroupBy && a.backupSourceOrder == b.backupSourceOrder &&
            a.backupQualityOrder == b.backupQualityOrder && a.backupGroupOrder == b.backupGroupOrder }
    ) { channels, sources, options ->
        if (options.groupDuplicateChannels) GuideStations.build(channels, options, sources) else null
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<LiveTvUiState> = combine(
        // Only what the lists use: saving the last channel, its picture quality or audio track
        // (on every channel change) used to rebuild every list over every channel, right when a
        // slower box needed its processor to start the new channel.
        combine(guideFilteredChannels, userState.distinctUntilChanged { a, b -> sameForLists(a, b) }, settings) { a, b, c -> Triple(a, b, c) },
        session.currentGroupId,
        searchQuery,
        combine(hasSources, com.nuvio.tv.livetv.parental.ParentalControls.unlocked) { h, _ -> h },
        stationIndex
    ) { (channels, user, s), groupIdRaw, query, hasSrc, stations ->
        buildUi(channels, user, s, groupIdRaw, query, hasSrc, stations = stations.takeIf { s.groupDuplicateChannels })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvUiState())

    /** Channels by backup name (see [backupName]), worked out once for the whole app; null until then. */
    private val backupIndex: Map<String, List<LiveChannel>>? get() = hooks.backupIndex

    /** A channel that won't play: another channel by the same name, if there is one. */
    override fun onLiveFailure(channelKey: String, canTry: (LiveChannel) -> Boolean): Boolean = switchToBackup(channelKey, canTry)

    /**
     * Back from the background more than a minute into a replay saved on this box as it played
     * ([inStreamMs] into the link playing): asked of the provider again from that point, as a skip
     * there is, with the seek bar on it, paused or playing as [plays] says. Played from its own
     * link again, its copy had to save everything up to that point first: it started near the
     * link's start and the player was then moved past what was saved ("Loading" for ever, or the
     * wrong place). Written in the time zone this replay already went by, so it's asked straight
     * away. False when it can't be: a portal replay (its link always starts at the show's start),
     * a recording, not the replay playing, or a skip still on its way.
     */
    override fun onCatchupResume(inStreamMs: Long, plays: Boolean): Boolean {
        val s = _catchup.value ?: return false
        val st = playback.state.value
        if (s.recordingId != null || s.channel.stalkerRef != null || st.catchupTitle == null || st.channelKey != s.channel.key) return false
        if (catchupZoneJob?.isActive == true || seekJob?.isActive == true) return false
        val catchup = s.channel.catchup ?: return false
        val absolute = s.program.startMs + s.baseOffsetMs + inStreamMs.coerceAtLeast(0L)
        val at = currentProgram(s.channel.key, absolute) ?: s.program
        if (!CatchupUrlBuilder.isAvailable(catchup, at.startMs, System.currentTimeMillis())) return false
        return startCatchup(s.channel, catchup, at, absolute - at.startMs,
            playlistZones.value[s.channel.sourceId]?.takeIf { it.isNotBlank() }, forceReload = true, plays = plays)
    }

    /** A replay that stopped: start it again from where it got to. */
    override fun onCatchupStalled(): Boolean {
        val s = _catchup.value
        val pos = catchupPositionMs()
        // A skip of yours on its way asks the provider itself, from its own point.
        if (seekJob?.isActive == true) return true
        return if (s == null || pos == null) false else {
            val absolute = s.program.startMs + pos
            val at = currentProgram(s.channel.key, absolute) ?: s.program
            playCatchup(s.channel, at, absolute - at.startMs, fresh = false)
        }
    }

    init {
        // The player's settings, audio memory and catch-up notes are kept by [hooks] for the
        // whole app; this screen only answers backup switches and stalled replays while open.
        hooks.register(this)
        viewModelScope.launch {
            displayChannels.collectLatest { channelKeyLookup.update(it) }
        }
        repository.ensureLoaded()
        // Coming back to Live TV after hours in the background: anything due is updated now.
        repository.refreshIfStale()
        viewModelScope.launch {
            while (true) {
                // Nothing to keep up to date while a movie or episode plays in Nuvio's player.
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                _now.value = System.currentTimeMillis()
                // Keep the hours around now loaded from the guide database as time passes.
                if (com.nuvio.tv.livetv.data.BackgroundWork.liveHold.value || com.nuvio.tv.livetv.data.BackgroundWork.nuvioPlaying.value) {
                    // A long full-screen session still needs the playing channel's now/next,
                    // without restarting all-channel browsing work alongside the video.
                    playback.playingChannel?.key?.let { repository.loadChannelsNow(listOf(it)) }
                    // Quick Channels, Up/Down browsing and the Multiview picker show what's on now
                    // on other channels too, and only now/next is kept for them: once the app has
                    // settled (not while the first channel starts), refill the pairs that ran out.
                    // Only channels whose show has ended are read, a few at a time.
                    if (android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime() > 60_000L) {
                        repository.loadChannelsNow(uiState.value.channels.take(32).map { it.key })
                        repository.ensureRange(_now.value - 3 * 3_600_000L, _now.value + 12 * 3_600_000L)
                    }
                } else {
                    repository.loadChannelsNow(uiState.value.channels.take(32).map { it.key })
                    repository.ensureRange(_now.value - 3 * 3_600_000L, _now.value + 12 * 3_600_000L)
                }
                delay(30_000)
            }
        }
        viewModelScope.launch {
            // Folded playlists in the group list stay folded between visits.
            if (!session.collapsedLoaded) {
                session.collapsedLoaded = true
                val saved = prefs.collapsedPlaylists()
                if (saved.isNotEmpty()) session.collapsedPlaylists.value = session.collapsedPlaylists.value + saved
            }
        }
        viewModelScope.launch {
            // Restore the remembered group once the user state is known.
            val remembered = prefs.userState.first()
            if (session.currentGroupId.value == null) {
                val s = prefs.currentSettings()
                session.currentGroupId.value = if (s.rememberLastGroup) remembered.lastGroupId else null
            }
        }
    }

    private fun sameForLists(a: LiveUserState, b: LiveUserState): Boolean = sameForLiveTvLists(a, b)

    // ------------------------------------------------------------ actions

    fun selectGroup(id: String) {
        session.currentGroupId.value = id
    }

    // ------------------------------------------------------------ sleep timer, quality

    /** Sleep timer: lives in the playback controller, so it works on every screen. */
    val sleepAtMs: StateFlow<Long?> = playback.sleepAtMs

    fun setSleepTimer(minutes: Int?) = playback.setSleepTimer(minutes)

    /** Remembers the picture quality a channel played at, for the guide's badges. */
    fun recordQuality(channelKey: String, height: Int) {
        val q = when {
            height >= 1800 -> "4K"
            height >= 1000 -> "FHD"
            height >= 700 -> "HD"
            height > 0 -> "SD"
            else -> return
        }
        if (userState.value.channelQuality[channelKey] == q) return
        viewModelScope.launch { prefs.setChannelQuality(channelKey, q) }
    }

    // ------------------------------------------------------------ reminders

    /** Sets or cancels "Remind me" for an upcoming show. */
    fun toggleReminder(channel: LiveChannel, program: EpgProgram) = viewModelScope.launch {
        val exists = userState.value.reminders.any { it.channelKey == channel.key && it.startMs == program.startMs }
        if (exists) prefs.removeReminder(channel.key, program.startMs)
        else prefs.addReminder(com.nuvio.tv.livetv.model.Reminder(channel.key, channel.name, program.title, program.startMs))
    }

    // ------------------------------------------------------------ parental controls

    fun parentalEnabled(): Boolean = com.nuvio.tv.livetv.parental.ParentalControls.enabled(settings.value)

    /** Opens a locked group with the PIN; false if the PIN is wrong. */
    fun unlockGroup(group: ChannelGroup, pin: String): Boolean =
        com.nuvio.tv.livetv.parental.ParentalControls.unlock(group.id, pin, settings.value)

    fun isGroupLockSet(groupId: String) = groupId in userState.value.lockedGroups

    fun setGroupLocked(groupId: String, locked: Boolean) = viewModelScope.launch { prefs.setGroupLocked(groupId, locked) }

    fun isGroupFavorite(groupId: String) = groupId in userState.value.favoriteGroups

    /** Stars a group so it's listed first (or takes the star off). */
    fun setGroupFavorite(groupId: String, favorite: Boolean) = viewModelScope.launch { prefs.setGroupFavorite(groupId, favorite) }

    fun checkPin(pin: String) = com.nuvio.tv.livetv.parental.ParentalControls.checkPin(pin, settings.value)

    /** The group the guide was showing before a search, for Back from the results. */
    private var searchReturnGroup: String? = null

    fun setSearchQuery(q: String) {
        val previous = session.currentGroupId.value
        if (previous != null && previous != ChannelGroup.SEARCH) searchReturnGroup = previous
        searchQuery.value = q
        session.currentGroupId.value = ChannelGroup.SEARCH
    }

    /** Back from search results: the group you were in before searching (or the first group). */
    fun leaveSearch() {
        searchQuery.value = ""
        val back = searchReturnGroup?.takeIf { id -> uiState.value.groups.any { it.id == id } }
        session.currentGroupId.value = back ?: uiState.value.defaultGroupId
        searchReturnGroup = null
    }

    /**
     * Switches from a channel that won't play to another one with the same name (a different
     * group or playlist: "US: ESPN HD" / "ESPN Backup"), other playlists first. Each one is tried
     * once; when none are left it stops and the channel shows its error as before.
     */
    private fun switchToBackup(failedKey: String, canTry: (LiveChannel) -> Boolean): Boolean {
        if (!settings.value.autoBackupChannel) return false
        val failed = playback.playingChannel?.takeIf { it.key == failedKey }
            ?: channelByKey(failedKey) ?: return false
        val pick = backupsFor(failed).firstOrNull { it.key != failedKey && canTry(it) } ?: return false
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${failed.name} won't play: switched to ${pick.name} (${pick.group})")
        com.nuvio.tv.livetv.record.LiveTvNotice.show(LiveTvTexts.trf("{0} isn't working right now. Switched to {1} from {2}.", failed.name, pick.name, pick.group))
        preview(pick)
        return true
    }

    /**
     * The bar's backup button: [ch] first, then every other channel with the same name (quality and
     * backup notes ignored, see [backupName]), other playlists first. Hidden channels and groups are
     * included; locked groups and other local stations ("FOX (WNYW)" vs "FOX (KTTV)") are not.
     * Empty when there are no others.
     */
    fun backupsFor(ch: LiveChannel): List<LiveChannel> {
        uiState.value.stations?.let { stations ->
            val feeds = stations.backups(ch.key) ?: return emptyList()
            val others = feeds.filter { it.key != ch.key && guideBackupLanguage(it) }
                .mapNotNull { channelByKey(it.key) }.filter(::canOfferAsBackup)
            return if (others.isEmpty()) emptyList() else listOf(ch) + others
        }
        val index = backupIndex ?: return emptyList()
        val name = backupName(ch.name)
        if (name.length < 2) return emptyList()
        val s = settings.value
        val locked = userState.value.lockedGroups
        val note = stationNote(ch.name)
        val others = index[name].orEmpty().asSequence()
            .filter { it.key != ch.key }
            .filter(::guideBackupLanguage)
            .filter { c -> val b = stationNote(c.name); note == null || b == null || note == b }
            .filter { !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(it.groupId, it.group, s, locked) }
            .distinctBy { it.key }
            .sortedBy { if (it.sourceId != ch.sourceId) 0 else 1 }
            .toList()
        return if (others.isEmpty()) emptyList() else listOf(ch) + others
    }

    private fun guideBackupLanguage(ch: LiveChannel): Boolean {
        return guideFilters.value.matchesLanguage(ch.name, ch.group, ch.guideLanguage)
    }

    /** Backup lists: false for channels in a locked group (as in [backupsFor]). */
    fun canOfferAsBackup(ch: LiveChannel): Boolean =
        !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, settings.value, userState.value.lockedGroups)

    private var guideProbe: com.nuvio.tv.livetv.sports.SportsProbeHost? = null
    private var guideProbeOwner: Any? = null

    internal suspend fun watchStationFeeds(key: String, feeds: List<LiveChannel>, onResults: (Map<String, com.nuvio.tv.livetv.sports.probe.SportsProbeResult>) -> Unit) {
        if (feeds.size < 2) return
        val probe = guideProbe ?: guideProbeProvider.get().bindGuide(viewModelScope) { id ->
            channelKeyLookup.find(displayChannels.value, id)
        }.also { guideProbe = it }
        val owner = Any()
        guideProbeOwner = owner
        probe.open(key, feeds, automatic = true)
        try {
            probe.results.collect { onResults(it) }
        } finally {
            if (guideProbeOwner === owner) {
                guideProbeOwner = null
                probe.close(key)
            }
        }
    }

    fun previewGuideChannel(channel: LiveChannel) {
        val feeds = uiState.value.alternatives(channel.key)
        val picked = guideProbe?.checkedGuideFeed(channel, feeds) ?: channel
        preview(if (picked.key == channel.key) channel else picked)
    }

    /** [watchedIn] is the group used for a selection outside the guide, such as Quick Channels. */
    fun preview(channel: LiveChannel, watchedIn: String? = null) {
        cancelPendingCatchup()
        guideProbe?.stop()
        _catchup.value = null
        // Another channel from a provider that's recording: the recording holds a connection.
        recorder.recordings.value.firstOrNull {
            it.isRecording && it.channelKey != channel.key &&
                repository.channels.value.firstOrNull { c -> c.key == it.channelKey }?.sourceId == channel.sourceId
        }?.let { rec ->
            if (playback.playingChannel?.key != channel.key) {
                com.nuvio.tv.livetv.record.LiveTvNotice.show(
                    LiveTvTexts.trf("Recording \"{0}\" is using a connection to this provider. If this channel doesn't play, your account may allow only one at a time.", rec.title)
                )
            }
        }
        playback.play(channel)
        // Remember the group you watched in, so Live TV reopens there (Favorites and your own
        // groups included). Only a group you were really looking at is saved: starting straight
        // in full screen, or playing from Sports / the Calendar / a launcher row, no longer
        // replaces it with the channel's own group or the default one.
        val shown = (watchedIn ?: session.currentGroupId.value)?.takeIf { it != ChannelGroup.SEARCH }
        viewModelScope.launch {
            val addToRecent = !isAdultChannel(channel)
            prefs.recordWatched(channel.key, addToRecent = addToRecent)
            val user = prefs.userState.first()
            if (shown != null) {
                if (channelInGroup(channel, shown, user)) {
                    prefs.setLastGroup(shown)
                    // Recently Watched brings you back to this group later (not to Recently
                    // Watched itself, which would replace the group it really lives in).
                    if (addToRecent && shown != ChannelGroup.RECENT) prefs.setRecentGroup(channel.key, shown)
                }
            } else if (user.lastGroupId == null) {
                prefs.setLastGroup(uiState.value.selectedGroupId)
            }
        }
    }

    /** Adult channels never show in Recently watched (by their name or their group's name). */
    fun isAdultChannel(ch: LiveChannel): Boolean =
        com.nuvio.tv.livetv.parental.ParentalControls.isAdult(ch.group) ||
            com.nuvio.tv.livetv.parental.ParentalControls.isAdult(ch.name)

    /**
     * The info panel's Recent row: channels watched before [currentKey], most recent first.
     * Never adult channels or ones in a group that's locked right now.
     */
    fun recentForPanel(currentKey: String?, limit: Int = 20): List<LiveChannel> {
        val user = userState.value
        val s = settings.value
        return user.recent.asSequence()
            .filter { it != currentKey }
            .mapNotNull { channelByKey(it) }
            .filter { ch ->
                !isAdultChannel(ch) &&
                    !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, s, user.lockedGroups)
            }
            .take(limit)
            .toList()
    }

    fun clearRecent() { viewModelScope.launch { prefs.clearRecent() } }

    /**
     * The channels in one of the Channel Row's lists (under the full play bar): recently watched
     * (never the channel playing), your favorites (in your favorites order), or one of your
     * playlist or own groups (in the guide's order). Locked groups' channels are never listed.
     */
    fun rowListChannels(listId: String, currentKey: String?): List<LiveChannel> {
        val user = userState.value
        val s = settings.value
        return when (listId) {
            com.nuvio.tv.livetv.model.PanelRowLists.RECENT -> recentForPanel(currentKey)
            com.nuvio.tv.livetv.model.PanelRowLists.FAVORITES -> user.favorites.asSequence()
                .mapNotNull { channelByKey(it) }
                .filter { ch -> !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, s, user.lockedGroups) }
                .take(ROW_LIST_MAX)
                .toList()
            else -> buildUi(displayChannels.value, user, s, listId, "", true, exactGroup = true)
                .channels.distinctBy { it.key }.take(ROW_LIST_MAX)
        }
    }

    /** Every channel in the current group, hidden ones included, for Manage visibility. */
    fun channelsWithHidden(): List<LiveChannel> {
        val user = userState.value.copy(hiddenChannels = emptySet())
        return buildUi(
            displayChannels.value, user, settings.value,
            session.currentGroupId.value ?: uiState.value.selectedGroupId, "", true
        ).channels
    }

    /** Every group you can hide (not Favorites, Recently watched or All), hidden ones included. */
    fun groupsWithHidden(): List<ChannelGroup> {
        val user = userState.value.copy(hiddenGroups = emptySet())
        return buildUi(displayChannels.value, user, settings.value, uiState.value.selectedGroupId, "", true)
            .groups.filter { !it.special && !it.id.startsWith(ChannelGroup.CUSTOM_PREFIX) }
    }

    fun saveGroupVisibility(inList: List<ChannelGroup>, hidden: Set<String>) = viewModelScope.launch {
        val ids = inList.map { it.id }.toSet()
        prefs.updateHiddenGroups(show = ids - hidden, hide = hidden intersect ids)
    }

    /** Saves Manage visibility: [hidden] is the full set of hidden keys among [inList]. */
    fun saveVisibility(inList: List<LiveChannel>, hidden: Set<String>) = viewModelScope.launch {
        val keys = inList.map { it.key }.toSet()
        prefs.updateHiddenChannels(show = keys - hidden, hide = hidden intersect keys)
    }

    fun updateSettings(transform: (LiveTvSettings) -> LiveTvSettings) {
        viewModelScope.launch { prefs.updateSettings(transform) }
    }

    /** Playlists as they are now, for naming groups in the gear panel's Quick Channels page. */
    private val playlistList: StateFlow<List<com.nuvio.tv.livetv.model.PlaylistSource>> = prefs.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Every group that can go in Quick Channels (the same list Settings shows). */
    fun rowGroupOptions(): List<RowGroupOption> =
        buildRowGroupOptions(userState.value, playlistList.value, repository.channels.value)

    fun requestGroupsOnReturn() {
        session.openGroupsOnReturn = true
    }

    fun consumeGroupsOnReturn(): Boolean =
        session.openGroupsOnReturn.also { session.openGroupsOnReturn = false }

    /** Whether the guide is being shown again after full screen (without using it up). */
    fun isReturningFromFullscreen(): Boolean = session.returningFromFullscreen

    /**
     * The group to show [channel] in when Live TV opens or you come back to it: the group you
     * watched it in (a custom group, Favorites…) if it's still there, otherwise the group on
     * screen, otherwise its own playlist group.
     */
    suspend fun groupToShow(channel: LiveChannel): String? {
        val ui = awaitGroups() ?: uiState.value
        val user = prefs.userState.first()
        val last = user.lastGroupId
        if (last != null && ui.groups.any { it.id == last } && channelInGroup(channel, last, user)) return last
        if (ui.channels.any { it.key == ui.rowKey(channel.key) }) return null // already showing
        return ui.groupFor(channel)
    }

    fun markFullscreenOpened() {
        session.returningFromFullscreen = true
    }

    /** True once, right after coming back from full screen. */
    fun consumeReturningFromFullscreen(): Boolean =
        session.returningFromFullscreen.also { session.returningFromFullscreen = false }

    /** The group list, once it has loaded (for opening Live TV on the groups). */
    suspend fun awaitGroups(): LiveTvUiState? =
        withTimeoutOrNull(10_000) { uiState.first { it.groups.size > 1 } }

    /** The catch-up program playing, and where in it the current stream starts. */
    data class CatchupSession(
        val channel: LiveChannel,
        val program: EpgProgram,
        val baseOffsetMs: Long,
        /** A recording from Recordings playing as its own show (the "program" is the recording). */
        val recordingId: String? = null,
        /**
         * Where in the program the replay was asked to start: the seek bar's place until it has
         * started (the player still holds the position of what played before). Null once started.
         */
        val startAtMs: Long? = null,
        /** That recording's poster as Recordings showed it (null: looked up here). */
        val recordingPoster: String? = null
    )

    /**
     * Plays a recording (picked in Recordings or the Calendar) full screen in this player, with
     * the catch-up seek bar; from where you left off unless [fromStart]. False if it can't
     * (gone, or nothing saved).
     */
    fun playRecording(recordingId: String, fromStart: Boolean, poster: String? = null): Boolean {
        val rec = recorder.recordings.value.firstOrNull { it.id == recordingId } ?: return false
        val file = recorder.playlistFile(rec)
        if (!file.isFile) return false
        val ctx = recorder.appContext
        val cid = com.nuvio.tv.livetv.record.RecordingResume.contentIdFor(rec.id)
        val resume = if (fromStart) 0L else com.nuvio.tv.livetv.record.RecordingResume.load(ctx, cid)?.first ?: 0L
        // Its own channel when it's still in a playlist (logo, name); else one made from what the
        // recording kept, which is only shown, never tuned to.
        val channel = channelByKey(rec.channelKey) ?: LiveChannel(
            key = rec.channelKey, sourceId = "", sourceName = "", name = rec.channelName, tvgId = null, tvgName = null,
            logo = rec.channelLogo, groupId = "", group = "", number = 0, url = ""
        )
        // The seek bar spans the recording itself; its times read as when it was recorded.
        val base = if (rec.fromCatchup && rec.programStartMs > 0) rec.programStartMs else rec.startedAtMs
        val lengthMs = (rec.durationSec * 1000).toLong().takeIf { it > 0 }
            ?: (rec.programStopMs - rec.programStartMs).coerceAtLeast(60_000L)
        val program = EpgProgram(
            startMs = base, stopMs = base + lengthMs, title = rec.title,
            description = rec.description, episode = rec.episode
        )
        cancelPendingCatchup()
        _catchup.value = CatchupSession(channel, program, 0L, recordingId = rec.id, recordingPoster = poster)
        _recordingEnded.value = null
        recordingSavedAt = 0L
        playback.playSavedRecording(channel, file, rec.title, rec.id, resume)
        return true
    }

    /** Leaving a recording played here: keep where you got to (Recordings shows it, Resume uses it), then stop. */
    fun stopRecordingPlayback() {
        val s = _catchup.value
        if (s?.recordingId != null && _recordingEnded.value == null) saveRecordingSpot(s)
        _recordingEnded.value = null
        _catchup.value = null
        playback.stop()
    }

    private var recordingSavedAt = 0L

    /** The next episode in a recording's folder, offered when the recording ends. */
    data class RecordingUpNext(val recordingId: String, val title: String, val episode: String)
    /** A recording played to its end: what comes next in its folder (null: none, so it closes). */
    data class RecordingEnd(val recordingId: String, val next: RecordingUpNext?)

    private val _recordingEnded = MutableStateFlow<RecordingEnd?>(null)
    val recordingEnded: StateFlow<RecordingEnd?> = _recordingEnded

    /** The episode after [recordingId] in its show's folder (Recordings' order), or null. */
    private fun nextInFolder(recordingId: String): RecordingUpNext? {
        val done = recorder.recordings.value.filter { !it.isRecording }
        val show = com.nuvio.tv.livetv.record.groupRecorded(done)
            .filterIsInstance<com.nuvio.tv.livetv.record.RecordedShow>()
            .firstOrNull { sh -> sh.episodes.any { it.id == recordingId } } ?: return null
        val i = show.episodes.indexOfFirst { it.id == recordingId }
        val next = show.episodes.getOrNull(i + 1) ?: return null
        if (!recorder.playlistFile(next).isFile) return null
        return RecordingUpNext(next.id, next.title, com.nuvio.tv.livetv.record.episodeLabel(next))
    }

    /** Plays the episode offered at the end. False if it can't be played. */
    fun playNextRecording(): Boolean {
        val next = _recordingEnded.value?.next ?: return false
        return playRecording(next.recordingId, fromStart = false)
    }

    private fun saveRecordingSpot(s: CatchupSession) {
        val id = s.recordingId ?: return
        if (playback.savedRecordingId != id) return
        val p = playback.player ?: return
        val dur = p.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: (s.program.stopMs - s.program.startMs)
        com.nuvio.tv.livetv.record.RecordingResume.save(
            recorder.appContext, com.nuvio.tv.livetv.record.RecordingResume.contentIdFor(id), p.currentPosition.coerceAtLeast(0), dur
        )
    }

    private val _catchup = MutableStateFlow<CatchupSession?>(null)
    val catchup: StateFlow<CatchupSession?> = _catchup
    init {
        viewModelScope.launch {
            _catchup.map { it?.takeIf { session -> session.recordingId == null }?.channel?.key }
                .distinctUntilChanged().collect { if (it == null) repository.releaseCatchupViewport() }
        }
    }

    /**
     * The waiting screen over a replay that's loading: its channel's logo and "Loading the replay",
     * on black (a replay just picked, or no picture could be kept), over the picture as it was
     * when you skipped ([frozen], a skip that asks the provider again), or over the video layer's
     * own last picture ([seeThrough], a skip inside the stream, which keeps it in place).
     * [instant]: up at once rather than fading in (a skip: the picture behind it is about to go).
     */
    internal data class ReplayWait(
        val channel: LiveChannel,
        val frozen: FrozenFrame? = null,
        val seeThrough: Boolean = false,
        val instant: Boolean = false
    )

    private val _replayWait = MutableStateFlow<ReplayWait?>(null)
    internal val replayWait: StateFlow<ReplayWait?> = _replayWait
    private var replayWaitJob: kotlinx.coroutines.Job? = null
    private var replayWaitSerial = 0
    /** The waiting screen is up for a replay that hasn't been asked for yet (its picture being kept, its time zone looked up). */
    private var replayWaitAsking = false
    /** A skip on its way (the picture is kept, the time zone looked up): where it goes, for the seek bar meanwhile. */
    private var pendingSeekMs: Long? = null
    private var seekJob: kotlinx.coroutines.Job? = null
    /** A replay waiting for its playlist's time zone before it's asked for. */
    private var catchupZoneJob: kotlinx.coroutines.Job? = null
    /** That replay was picked (not a skip): it's on its way and replaces what plays now. */
    private var catchupZonePicked = false

    /** A replay just picked is waiting for its time zone: skips and restarts of what plays now don't count. */
    private fun catchupPickPending() = catchupZonePicked && catchupZoneJob?.isActive == true
    /** The last [playCatchup] went to look up the time zone first (asked for later, not straight away). */
    private var catchupDeferred = false

    init {
        // Once a replay asked for has started, the seek bar goes by the player again (see catchupPositionMs).
        viewModelScope.launch {
            playback.state.map { it.started }.distinctUntilChanged().collect { started ->
                if (started) _catchup.value?.takeIf { it.startAtMs != null }?.let { _catchup.value = it.copy(startAtMs = null) }
            }
        }
    }

    /**
     * Shows [wait] until the replay shows a picture and has loaded enough to play, can't be
     * played, or something else plays. [reload]: the replay is (about to be) asked for again, so
     * first that ([asked]: it already has been), then its first picture. Otherwise a skip inside
     * the stream playing: only if no picture comes within [graceMs].
     */
    private fun showReplayWait(wait: ReplayWait, reload: Boolean, graceMs: Long = 0L, asked: Boolean = false) {
        // The one it replaces mustn't take the screen down as it stops.
        val serial = ++replayWaitSerial
        replayWaitJob?.cancel()
        replayWaitAsking = false
        val key = wait.channel.key
        val picturesBefore = playback.pictures.value
        val requestsBefore = playback.requests.value
        // The picture, once it's loaded enough to play (or paused there): the first picture shows
        // while the player is still loading, and the screen went on it, the small "Loading…"
        // coming up straight after.
        fun over(s: LivePlaybackState, pictures: Int) =
            s.error != null || s.catchupTitle == null || s.channelKey != key ||
                ((if (reload) s.pictureShown else pictures > picturesBefore) && !s.isBuffering) ||
                (s.isPlaying && playback.playingWithoutPicture())
        val watch = combine(playback.state, playback.pictures) { s, n -> s to n }
        replayWaitJob = viewModelScope.launch {
            try {
                if (graceMs > 0) {
                    // Quick enough: no waiting screen at all.
                    if (withTimeoutOrNull(graceMs) { playback.pictures.first { it > picturesBefore } } != null) return@launch
                    if (over(playback.state.value, playback.pictures.value)) return@launch
                }
                _replayWait.value = wait
                if (reload && !asked) {
                    // The replay asked for (its picture kept and its time zone looked up first, a
                    // few seconds at most). Nothing asked for after all: nothing to wait for.
                    replayWaitAsking = true
                    val asked = withTimeoutOrNull(REPLAY_ASK_WAIT_MS) { playback.requests.first { it > requestsBefore } }
                    replayWaitAsking = false
                    if (asked == null) return@launch
                }
                // Its picture, a problem (shown instead), or live / another channel. Playing with
                // no picture yet: a few seconds more (a picture this TV can't show never comes).
                // Never for ever: past that, the small "Loading…" takes over.
                withTimeoutOrNull(REPLAY_WAIT_MAX_MS) {
                    val (s, n) = watch.first { (s, n) -> over(s, n) || s.isPlaying }
                    if (!over(s, n)) withTimeoutOrNull(PLAYING_NO_PICTURE_MS) { watch.first { (s2, n2) -> over(s2, n2) } }
                }
            } finally {
                if (replayWaitSerial == serial) {
                    replayWaitAsking = false
                    _replayWait.value = null
                }
            }
        }
    }

    /**
     * [wait] over a replay whose copy is on its way, until the copy's picture. A copy read again
     * after a skip follows a picture already shown, so it waits for a new one.
     */
    private fun waitForCopy(wait: ReplayWait) =
        if (playback.state.value.pictureShown) showReplayWait(wait, reload = false)
        else showReplayWait(wait, reload = true, asked = true)

    /** A replay just picked: the waiting screen, on black, until its first picture. */
    private fun markReplayOpening(channel: LiveChannel) = showReplayWait(ReplayWait(channel), reload = true)

    private fun clearReplayWait() {
        replayWaitSerial++
        replayWaitJob?.cancel()
        replayWaitAsking = false
        _replayWait.value = null
    }

    /**
     * Something else chosen (another skip, back to live, another channel, a replay or recording
     * picked): a skip or a replay not asked for yet is dropped, with its waiting screen.
     */
    private fun cancelPendingCatchup() {
        seekJob?.cancel()
        seekJob = null
        catchupZoneJob?.cancel()
        catchupZoneJob = null
        pendingSeekMs = null
        if (replayWaitAsking) clearReplayWait()
    }

    /** Waits until [count] screen frames have been drawn (so the waiting screen is up). */
    private suspend fun awaitFrames(count: Int) = repeat(count) {
        kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
            val callback = android.view.Choreographer.FrameCallback { if (cont.isActive) cont.resumeWith(Result.success(Unit)) }
            android.view.Choreographer.getInstance().postFrameCallback(callback)
            cont.invokeOnCancellation { android.view.Choreographer.getInstance().removeFrameCallback(callback) }
        }
    }

    /**
     * Plays [program] from the archive, starting [offsetMs] into it. [fresh]: a replay picked now
     * (false for a skip inside the replay playing, or it carrying on), which gets the waiting screen.
     */
    fun playCatchup(channel: LiveChannel, program: EpgProgram, offsetMs: Long = 0L, fresh: Boolean = true, useChoice: Boolean = true): Boolean {
        if (program.channelNameSchedule != null) return false
        // A replay just picked and on its way replaces what plays now: no restart of that.
        if (!fresh && catchupPickPending()) return true
        // Another copy chosen for this channel's replays (HD for an FHD one that came in too
        // slowly): played there, from the same time.
        if (fresh && useChoice) chosenReplayCopy(channel, program.startMs + offsetMs.coerceAtLeast(0L))?.let { copy ->
            val absolute = program.startMs + offsetMs.coerceAtLeast(0L)
            val at = programs.value[copy.key].orEmpty().firstOrNull { absolute >= it.startMs && absolute < it.stopMs } ?: program
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up on ${channel.name}: played on ${copy.name}, as chosen for this channel's replays")
            com.nuvio.tv.livetv.record.LiveTvNotice.show(LiveTvTexts.trf("Replay on {0} (your choice for this channel)", copy.name))
            return playCatchup(copy, at, absolute - at.startMs, fresh = true, useChoice = false)
        }
        // A replay still waiting for its time zone gives way to this one; one just picked also
        // replaces a skip on its way.
        if (fresh) cancelPendingCatchup() else { catchupZoneJob?.cancel(); catchupZoneJob = null }
        catchupDeferred = false
        val catchup = channel.catchup ?: return false
        val now = System.currentTimeMillis()
        if (!CatchupUrlBuilder.isAvailable(catchup, program.startMs, now)) return false
        channel.stalkerRef?.let { live ->
            // Portal archive identifiers refer to whole programmes, not Xtream timestamps.
            val programmeId = program.providerProgramId?.takeIf { it.isNotBlank() } ?: return false
            if (program.providerSourceIdentity != live.sourceIdentity) return false
            val archive = live.copy(kind = com.nuvio.stalker.StalkerContentKind.ARCHIVE,
                command = "", programId = programmeId)
            if (fresh) markReplayOpening(channel)
            playback.play(channel, catchupTitle = program.title, catchupStartMs = program.startMs,
                catchupLeadMs = offsetMs.coerceAtLeast(0L), stalkerStream = archive, forceReload = !fresh)
            _catchup.value = CatchupSession(channel, program, 0L, startAtMs = offsetMs.coerceAtLeast(0L))
            pendingSeekMs = null
            repository.ensureChannelSchedule(channel.key)
            // Kept loaded around where the replay is, even once the guide and its group are gone.
            repository.ensureCatchupRange(channel.key, program.startMs + offsetMs - settings.value.epgOffsetMinutes * 60_000L)
            return true
        }
        // The time zone picked for this playlist, else the server's. Not known yet (M3U from an
        // Xtream server, or a login whose server didn't say): learn it first (a few seconds at
        // most), then play, so the replay starts at the right time. Once found it's saved with
        // the playlist; until then it's asked again on later replays.
        val knownZone = playlistZones.value[channel.sourceId]
        if (!knownZone.isNullOrBlank()) {
            // A zone worked out from the server's clock or guide is checked again now and then
            // in the background (clock changes); never one picked in settings.
            if (playlistPickedZones.value[channel.sourceId].isNullOrBlank()) repository.recheckServerZone(channel)
            return startCatchup(channel, catchup, program, offsetMs, knownZone, markWait = fresh, forceReload = !fresh)
        }
        if (Regex("""/(?:live/)?[^/]+/[^/]+/\d+(\.[a-z0-9]+)?(\?.*)?$""", RegexOption.IGNORE_CASE).containsMatchIn(channel.url)) {
            // The waiting screen from now, while the time zone is looked up.
            if (fresh) markReplayOpening(channel)
            catchupDeferred = true
            catchupZonePicked = fresh
            val stopsBefore = playback.stops.value
            catchupZoneJob = viewModelScope.launch {
                val tz = kotlinx.coroutines.withTimeoutOrNull(ZONE_WAIT_MS) { repository.learnServerZone(channel) }
                // Stopped meanwhile (Back to the guide with no preview, Nuvio's player opened):
                // not wanted any more.
                val started = playback.stops.value == stopsBefore &&
                    startCatchup(channel, catchup, program, offsetMs, tz ?: playlistZones.value[channel.sourceId]?.takeIf { it.isNotBlank() },
                        forceReload = !fresh)
                // Couldn't be asked for after all: no waiting screen (a picked replay's, or a skip's).
                if (!started) {
                    pendingSeekMs = null
                    if (_replayWait.value?.channel?.key == channel.key) clearReplayWait()
                }
            }
            return true
        }
        return startCatchup(channel, catchup, program, offsetMs, playlistZones.value[channel.sourceId], markWait = fresh, forceReload = !fresh)
    }

    private fun startCatchup(
        channel: LiveChannel,
        catchup: com.nuvio.tv.livetv.model.CatchupInfo,
        program: EpgProgram,
        offsetMs: Long,
        zone: String?,
        /** Show the waiting screen (already shown when the time zone had to be looked up first). */
        markWait: Boolean = false,
        /** A skip or a restart: the link is started again even if it's the one playing. */
        forceReload: Boolean = false,
        /** Plays once in (false: there paused, a replay paused before the background picked up again). */
        plays: Boolean = true
    ): Boolean {
        val now = System.currentTimeMillis()
        // The guide's time shift is taken back off (the archive goes by the guide's own times),
        // then the playlist's catch-up time shift added, for providers whose archive is on
        // another clock. (The old one-for-everything values are 0 once moved onto each source.)
        val shift = repository.guideShiftMs(channel, userState.value.epgOverrides) +
            settings.value.epgOffsetMinutes * 60_000L - settings.value.catchupShiftMinutes * 60_000L -
            (playlistCatchupShifts.value[channel.sourceId] ?: 0) * 60_000L
        val start = program.startMs + offsetMs.coerceAtLeast(0)
        // Ask for more than the show itself: up to 3 hours past its end (but not past what has
        // aired). Shows that run over keep playing, and the next show follows on seamlessly.
        val windowStop = maxOf(program.stopMs, minOf(now - 30_000, program.stopMs + CONTINUE_MS))
        val url = CatchupUrlBuilder.build(
            channel.url, catchup, start - shift, windowStop - shift, now,
            preferHls = settings.value.catchupPreferHls &&
                now - (playlistNoHls.value[channel.sourceId] ?: 0L) > HLS_RETRY_MS,
            serverTimezone = zone
        ) ?: return false
        if (zone.isNullOrBlank()) warnZoneUnknown(channel.sourceId, url)
        // Xtream links only name whole minutes, so the replay begins up to a minute before the
        // point asked for. The player skips that bit once the replay is in, and the seek bar goes
        // by where the replay really begins (before, a 30 s skip could land 20 s further back
        // while the bar said it had gone forward).
        val correctionMs = (catchup.correctionHours * 3_600_000).toLong()
        val lead = if (CatchupUrlBuilder.wholeMinutes(url)) Math.floorMod(start - shift + correctionMs, 60_000L) else 0L
        val from = start - lead
        // The kind of link that worked last time on this provider goes first, so a skip doesn't
        // wait on links the provider never answers (each one that sends nothing costs 15 s).
        val links = CatchupUrlBuilder.preferForm(
            url,
            CatchupUrlBuilder.alternatives(
                url, zone,
                // The show alone, but half an hour at least (of what has aired): a skip to a
                // show's last minute on a provider that only answers this kind of link got a
                // one-minute replay, asked again at its end, with a wait each time.
                showMinutes = (maxOf(program.stopMs, minOf(from + SHORT_LINK_MIN_MS, now - 30_000)) - from) / 60_000,
                airedMinutes = if (now < program.stopMs) (now - from) / 60_000 else null
            ),
            catchupForms[channel.sourceId]
        ).let { all ->
            // HLS found not to work on this provider (the TS link played after it sent nothing):
            // its HLS forms aren't tried after the TS ones either, for that week. Before, only the
            // first link stopped being HLS, and each replay that had to move on to another link
            // still waited on an HLS one (PureTv: 8.5 s more before the picture).
            val noHls = !url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) &&
                now - (playlistNoHls.value[channel.sourceId] ?: 0L) <= HLS_RETRY_MS
            if (noHls) all.filterNot { it.substringBefore('?').endsWith(".m3u8", ignoreCase = true) }.ifEmpty { all } else all
        }
        // The waiting screen up before this pick's own (a kept picture, while a skip loads).
        val upBefore = _replayWait.value?.takeIf { it.channel.key == channel.key && !it.seeThrough }
        if (markWait) markReplayOpening(channel)
        val requestsBefore = playback.requests.value
        playback.play(
            channel, overrideUrl = links.first(), catchupTitle = program.title,
            fallbacks = links.drop(1),
            catchupStartMs = start,
            catchupLeadMs = lead,
            catchupPrimaryUrl = url,
            // Only checked against the stream's own clock when no time shift is set (a shift
            // makes the stream's clock differ from the guide on purpose).
            catchupExpectWallMs = if (shift == 0L && correctionMs == 0L) from else null,
            forceReload = forceReload,
            plays = plays
        )
        pendingSeekMs = null
        if (playback.requests.value == requestsBefore) {
            // Picked again while it plays (the same link, e.g. OK on the show in the preview to
            // go full screen): it carries on as it is, with its own place in the show.
            if (_catchup.value?.channel?.key != channel.key) _catchup.value = CatchupSession(channel, program, offsetMs.coerceAtLeast(0) - lead)
            _replayWait.value?.takeIf { it.channel.key == channel.key }?.let { w ->
                // Still loading (its copy on its way, or not started): the waiting screen stays
                // until its picture; else there's nothing to wait for.
                when {
                    playback.copyOnItsWay() -> waitForCopy(upBefore ?: w)
                    playback.state.value.started -> clearReplayWait()
                    else -> showReplayWait(w, reload = true, asked = true)
                }
            }
            repository.ensureChannelSchedule(channel.key)
            repository.ensureCatchupRange(channel.key, start - settings.value.epgOffsetMinutes * 60_000L)
            return true
        }
        _catchup.value = CatchupSession(channel, program, offsetMs.coerceAtLeast(0) - lead, startAtMs = offsetMs.coerceAtLeast(0))
        // Load this channel's full schedule, so catch-up can follow on into later shows.
        repository.ensureChannelSchedule(channel.key)
        // Kept loaded around where the replay is, even once the guide and its group are gone.
        repository.ensureCatchupRange(channel.key, start - settings.value.epgOffsetMinutes * 60_000L)
        return true
    }

    /**
     * The server's time zone couldn't be found, so catch-up times are written in the TV's own
     * zone and can land on a show hours away: says once per playlist (per app run) where to set it.
     */
    private fun warnZoneUnknown(sourceId: String?, url: String) {
        if (sourceId == null || CatchupUrlBuilder.askedStamp(url) == null) return
        if (!zoneWarned.add(sourceId)) return
        viewModelScope.launch {
            val name = prefs.currentPlaylists().firstOrNull { it.id == sourceId }?.name ?: return@launch
            com.nuvio.tv.livetv.record.LiveTvNotice.show(
                LiveTvTexts.trf("\"{0}\" didn't say its time zone, so replays may start at the wrong time. Pick it under Catch-up time zone in the playlist's menu in Settings", name)
            )
        }
    }

    /** Playlist id -> the kind of catch-up link that last worked there (this session only, shared by every screen). */
    private val catchupForms: java.util.concurrent.ConcurrentHashMap<String, String> get() = hooks.catchupForms

    /** Playlist id -> when HLS catch-up last failed there (see [PlaylistSource.catchupNoHlsSince]). */
    private val playlistNoHls: StateFlow<Map<String, Long>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupNoHlsSince } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> its catch-up time shift, in minutes. */
    private val playlistCatchupShifts: StateFlow<Map<String, Int>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupShiftMinutes } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> the time zone catch-up links are written in (picked in settings, else the server's). */
    private val playlistZones: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupZone } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> the catch-up time zone picked in its settings ("" = Automatic). */
    private val playlistPickedZones: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupTimezone } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * Catch-up carries on into the next show: when playback passes the end of the show it
     * started on, the title, info and seek bar move to the next show; if the replay window
     * ends, a new one starts from that point.
     */
    fun followCatchup() {
        val s = _catchup.value ?: return
        if (s.recordingId != null) {
            // A recording: no provider. Its spot is kept every few seconds; at its end it's marked
            // watched and the next episode in its folder is offered (or it closes).
            val p = playback.player
            if (_recordingEnded.value == null && playback.savedRecordingId == s.recordingId &&
                p?.playbackState == androidx.media3.common.Player.STATE_ENDED
            ) {
                com.nuvio.tv.livetv.record.RecordingResume.markWatched(recorder.appContext, s.recordingId)
                _recordingEnded.value = RecordingEnd(s.recordingId, nextInFolder(s.recordingId))
                return
            }
            // Still being recorded: the seek bar's length grows with it (it was fixed at the
            // length when opened, so you couldn't seek past that point).
            recorder.recordings.value.firstOrNull { it.id == s.recordingId }?.let { rec ->
                val known = p?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L
                val saved = maxOf((rec.durationSec * 1000).toLong(), known)
                if (saved > s.program.stopMs - s.program.startMs + 2_000) {
                    _catchup.value = s.copy(program = s.program.copy(stopMs = s.program.startMs + saved))
                }
            }
            val now = System.currentTimeMillis()
            if (now - recordingSavedAt > 5_000) { recordingSavedAt = now; saveRecordingSpot(s) }
            return
        }
        // Asked for and not started yet: nothing to follow (it's where it was asked to start).
        if (s.startAtMs != null && !playback.state.value.started) return
        // A skip on its way goes by the show as it is now: moved on to the next one meanwhile,
        // its point was read as one in that show (the seek bar and title jumped a show ahead).
        if (pendingSeekMs != null) return
        val pos = catchupPositionMs() ?: return
        val absolute = s.program.startMs + pos
        repository.ensureCatchupRange(s.channel.key, absolute - settings.value.epgOffsetMinutes * 60_000L)
        // Past the end of its show: the title, info and seek bar move on (before the check below:
        // a replay that ended past its show had no show to ask the rest of, and stopped there).
        if (absolute >= s.program.stopMs) moveCatchupOn(s, absolute)
        if (playback.player?.playbackState == androidx.media3.common.Player.STATE_ENDED) {
            // The window we asked for ran out, or the copy's save stopped early: start a new one
            // right where we are.
            continueEndedCatchup()
        }
    }

    /** The replay of [s] has played past its show, to [absolute]: the session moves to the show on then. */
    private fun moveCatchupOn(s: CatchupSession, absolute: Long): CatchupSession {
        val list = programs.value[s.channel.key].orEmpty()
        val next = showAfter(s.program, list, absolute)
        if (next.startMs == s.program.startMs && next.stopMs == s.program.stopMs) return s
        if (list.none { it.startMs == next.startMs }) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Catch-up: the guide has no show after \"${s.program.title}\" on ${s.channel.name}; the seek bar carries on by the clock"
            )
        }
        val moved = CatchupSession(s.channel, next, s.program.startMs + s.baseOffsetMs - next.startMs)
        _catchup.value = moved
        playback.setCatchupTitle(next.title)
        return moved
    }

    private fun catchupStartPossible(channel: LiveChannel): Boolean {
        val p = currentProgram(channel.key) ?: return false
        if (channel.stalkerRef != null && (p.providerProgramId.isNullOrBlank() || p.providerSourceIdentity != channel.stalkerRef.sourceIdentity)) return false
        return CatchupUrlBuilder.isAvailable(channel, p, System.currentTimeMillis())
    }

    /** True if the show on now can be replayed through the channel's catch-up (so live can skip back into it). */
    fun canReplayNow(channel: LiveChannel): Boolean = catchupStartPossible(channel)

    /**
     * Live (or paused) on a catch-up channel, skipped back to [atMs] (wall clock): plays the show
     * on at that moment through catch-up, from there. The time into that show, or null if it can't.
     */
    /**
     * A skip in the replay playing, to [offsetMs] into the show that started at [programStartMs]:
     * the show the skip was made in. The replay may have run on into the next show since (skips
     * wait a moment for more presses): the point is then worked out in the show playing now.
     * Before, the old show's point was applied to the new one (10 s back at the very end of a show
     * went to its last seconds' place in the next: an hour ahead). Outside the show playing (a
     * skip back past its start, or on past its end): the replay moves to the show on then (see
     * [seekCatchupAcross]).
     */
    fun seekCatchupTo(programStartMs: Long, offsetMs: Long) {
        val s = _catchup.value ?: return
        val inShow = offsetMs + (programStartMs - s.program.startMs)
        if (s.recordingId != null || inShow in 0 until s.program.stopMs - s.program.startMs) {
            seekCatchupTo(inShow.coerceAtLeast(0L)); return
        }
        seekCatchupAcross(s, s.program.startMs + inShow)
    }

    /**
     * A skip in the replay of [s] to [atMs] (wall clock), outside its show: back into the shows
     * before it, or on into the ones after. The replay moves to the show on then (its title, info
     * and seek bar) and goes there: inside what the stream already holds (the copy saved on this
     * box, or a replay that ran on from an earlier show) without asking the provider, else that
     * show is asked for from that point, over the picture kept, like any skip. A show the
     * provider no longer keeps (or one before the guide's first): to the edge of the show playing,
     * as before.
     */
    private fun seekCatchupAcross(s: CatchupSession, atMs: Long) {
        if (catchupPickPending()) return
        val back = atMs < s.program.startMs
        val p = showAt(s.program, programs.value[s.channel.key].orEmpty(), atMs, s.channel.name)
        if (p == null || !CatchupUrlBuilder.isAvailable(s.channel, p, System.currentTimeMillis())) {
            seekCatchupTo(if (back) 0L else s.program.stopMs - s.program.startMs)
            return
        }
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Catch-up: skipped ${if (back) "back" else "on"} out of \"${s.program.title}\" into \"${p.title}\" " +
                "(${(atMs - p.startMs) / 60_000} min in) on ${s.channel.name}"
        )
        // The same stream, now counted in that show (see moveCatchupOn).
        _catchup.value = CatchupSession(
            s.channel, p, s.program.startMs + s.baseOffsetMs - p.startMs,
            startAtMs = s.startAtMs?.let { s.program.startMs + it - p.startMs }
        )
        playback.setCatchupTitle(p.title)
        seekCatchupTo(atMs - p.startMs)
    }

    /**
     * How far back (wall clock) the replay playing can be skipped: the start of the oldest show in
     * the guide the provider still keeps. Null for a recording, or with nothing older to go to.
     */
    fun catchupEarliestMs(): Long? {
        val s = _catchup.value ?: return null
        if (s.recordingId != null) return null
        val now = System.currentTimeMillis()
        return programs.value[s.channel.key].orEmpty()
            .filter { it.startMs < s.program.startMs && CatchupUrlBuilder.isAvailable(s.channel, it, now) }
            .minOfOrNull { it.startMs }
    }

    /** The show a skip to [atMs] (wall clock) lands in, in the replay playing (see [showAt]). */
    fun catchupShowAt(atMs: Long): EpgProgram? {
        val s = _catchup.value ?: return null
        if (s.recordingId != null) return s.program
        return showAt(s.program, programs.value[s.channel.key].orEmpty(), atMs, s.channel.name)
    }

    fun replayFrom(channel: LiveChannel, atMs: Long): Long? {
        val p = programs.value[channel.key]?.firstOrNull { atMs >= it.startMs && atMs < it.stopMs } ?: return null
        val offset = (atMs - p.startMs).coerceAtLeast(0L)
        return if (playCatchup(channel, p, offset)) offset else null
    }

    /** True if the show on now can be watched from its beginning: catch-up, or a recording running on the channel. */
    fun canWatchFromStart(channel: LiveChannel): Boolean =
        catchupStartPossible(channel) || recorder.activeFor(channel.key) != null

    /** What "from the beginning" means here: the whole show (catch-up), or from where the recording began. */
    fun restartLabel(channel: LiveChannel): String =
        if (catchupStartPossible(channel)) "Watch from the beginning" else "Watch from the start of the recording"

    /** Restarts the show that's on now, from its beginning (catch-up), or from the start of the running recording. */
    fun watchFromStart(channel: LiveChannel): Boolean {
        if (catchupStartPossible(channel)) {
            return currentProgram(channel.key)?.let { playCatchup(channel, it, 0L) } ?: false
        }
        val rec = recorder.activeFor(channel.key) ?: return false
        if (playback.playingChannel?.key != channel.key) preview(channel)
        playback.playFromRecording(recorder.playlistFile(rec), fromStart = true)
        return true
    }

    /** Where playback is, as time into the catch-up program. */
    fun catchupPositionMs(): Long? {
        val s = _catchup.value ?: return null
        // A skip on its way: where it goes.
        pendingSeekMs?.let { return it }
        // Asked for and not started yet: where it was asked to start. The player still has the
        // position of what played before, which read as a jump on the seek bar and could move the
        // title on to a later show.
        s.startAtMs?.let { if (s.recordingId == null && !playback.state.value.started) return it.coerceAtLeast(0) }
        // A replay that came as the live stream's rewind window: go by the stream's clock.
        playback.archiveOffsetMs(s.program.startMs)?.let { return it.coerceAtLeast(0) }
        val pos = playback.player?.currentPosition ?: 0L
        return (s.baseOffsetMs + pos.coerceAtLeast(0)).coerceAtLeast(0)
    }

    /**
     * How far into the catch-up program you can seek without waiting (the seek bar's lighter
     * part): the end of what's saved on this box with Faster Catch-Up Skipping, or else what the
     * player has loaded ahead when skips stay inside the replay. Null: the whole show (recordings,
     * which are all on the box) or not known (a replay that asks the provider again on a skip).
     */
    fun catchupReadyUntilMs(): Long? {
        val s = _catchup.value ?: return null
        if (s.recordingId != null) return null
        playback.replaySavedMs()?.let { return s.baseOffsetMs + it }
        if (!playback.catchupSeekInStream()) return null
        val p = playback.player ?: return null
        val ahead = p.bufferedPosition - p.currentPosition
        if (ahead <= 0) return null
        return (catchupPositionMs() ?: return null) + ahead
    }

    /**
     * Where the stretch you can seek in without waiting starts (ms into the program), with
     * [catchupReadyUntilMs] its end: the copy saved on this box starts where it was asked for
     * (not at the program's start); loaded ahead in the stream, at where you are.
     */
    fun catchupReadyFromMs(): Long? {
        val s = _catchup.value ?: return null
        if (s.recordingId != null) return null
        if (playback.replaySavedMs() != null) return s.baseOffsetMs.coerceAtLeast(0L)
        if (!playback.catchupSeekInStream()) return null
        return catchupPositionMs()
    }

    /**
     * Seeks the catch-up program to [offsetMs]. Seeks inside the stream when the provider allows
     * it; otherwise asks the provider for the archive again, starting at that point.
     */
    fun seekCatchupTo(offsetMs: Long) {
        val s = _catchup.value ?: return
        val now = System.currentTimeMillis()
        val latest = (minOf(s.program.stopMs, now - 15_000) - s.program.startMs).coerceAtLeast(0)
        if (s.recordingId != null) {
            // A recording: just move within it (never asks the provider).
            val p = playback.player ?: return
            // The longer of what the player has read and what's saved so far (one still being
            // recorded grows before the player next reads its list).
            val dur = maxOf(
                p.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L,
                s.program.stopMs - s.program.startMs
            )
            p.seekTo(offsetMs.coerceIn(0, (dur - 1_000).coerceAtLeast(0)))
            return
        }
        val target = offsetMs.coerceIn(0, latest)
        // A replay just picked is on its way and replaces this one.
        if (catchupPickPending()) return
        // A resume after the background gives way to it.
        playback.noteSkip()
        // The waiting screen up over this replay (on black, or a kept picture) stays as it is for
        // another skip that asks again.
        val upBefore = _replayWait.value?.takeIf { it.channel.key == s.channel.key && !it.seeThrough }
        // A skip still on its way gives way to this one.
        cancelPendingCatchup()
        playback.cancelCatchupLead()
        val p = playback.player
        val inStream = target - s.baseOffsetMs
        // The replay's copy on its way (not playing yet): it starts at the new point instead, when
        // that's in it or about to be. The waiting screen up over it (or the small "Loading…")
        // stays until its picture.
        if (playback.retargetCopy(inStream)) {
            // The waiting screen of a skip still waiting for the time zone went with it (see
            // cancelPendingCatchup): back over the copy on its way.
            if (_replayWait.value == null && upBefore != null) waitForCopy(upBefore)
            _catchup.value?.takeIf { it.startAtMs != null }?.let { _catchup.value = it.copy(startAtMs = target) }
            return
        }
        val saved = playback.replaySavedMs()
        // Where the skip lands in the stream playing, when it can go there without asking the
        // provider again: the live stream's rewind window (by its clock); the copy saved on this
        // box, anywhere between where it starts and what's saved so far (by what's saved, not by
        // what the player last read of the copy's list: it's played as a growing "live" list,
        // whose length and seekable flag lagged behind, so a skip inside the copy asked the
        // provider again); or an HLS replay that can be skipped through.
        val streamAt: Long? = playback.archiveSeekTarget(s.program.startMs, target)
            ?: inStream.takeIf { p != null && saved != null && it >= 0 && it <= saved }
            ?: inStream.takeIf {
                p != null && playback.catchupSeekInStream() && p.isCurrentMediaItemSeekable &&
                    p.duration != androidx.media3.common.C.TIME_UNSET && it >= 0 && it <= p.duration
            }
        fun overKeptPicture(reload: Boolean, letGo: () -> Boolean) = this@LiveTvViewModel.overKeptPicture(s, target, upBefore, reload, letGo)
        if (p != null && streamAt != null && playback.copyRereadNeeded(streamAt)) {
            // In the copy, past what the player has read of its list: the copy is read again from
            // there, which lets go of the picture for a moment (see overKeptPicture).
            overKeptPicture(reload = false) {
                val done = playback.rereadCopyAt(streamAt)
                if (done) {
                    pendingSeekMs = null
                    // Not started yet: the seek bar goes by the player now (it's at the new point).
                    _catchup.value?.takeIf { it.startAtMs != null }?.let { _catchup.value = it.copy(startAtMs = null) }
                }
                done
            }
            return
        }
        if (p != null && streamAt != null) {
            val loaded = playback.loadedAt(streamAt)
            p.seekTo(streamAt)
            // Not loaded yet (from the provider, or a part of the copy the player hasn't read):
            // the waiting screen if it's slow, over the last picture, which stays in place. One
            // already up while the replay loads (on black, or on a kept picture) stays as it is:
            // it ends with the replay's first picture, wherever that is.
            val up = _replayWait.value?.let { it.channel.key == s.channel.key && !it.seeThrough } == true
            if (!loaded && !up) showReplayWait(ReplayWait(s.channel, seeThrough = true), reload = false, graceMs = SEEK_GRACE_MS)
            // Not started yet: the seek bar goes by the player now (it's at the new point).
            _catchup.value?.takeIf { it.startAtMs != null }?.let { _catchup.value = it.copy(startAtMs = null) }
            return
        }
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Catch-up: skip to ${target / 60_000} min asks the provider again " +
                "(copy starts at ${s.baseOffsetMs / 60_000} min, saved ${saved?.let { "${it / 60_000} min" } ?: "none"}, " +
                "player length ${p?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET }?.let { "${it / 60_000} min" } ?: "unknown"})"
        )
        // The provider is asked again, with the picture kept under the waiting screen meanwhile.
        overKeptPicture(reload = true) {
            val requestsBefore = playback.requests.value
            val asked = playCatchup(s.channel, s.program, target, fresh = false)
            // Not asked for (no replay there any more), or the same link as the one playing (a skip
            // within the minute that link starts at changes nothing): nothing to wait for. (With
            // the time zone to look up first, that's found out once it's asked for.)
            asked && (catchupDeferred || playback.requests.value != requestsBefore)
        }
    }

    /** The replay of [s] is still what plays (not another channel, a recording, or live). */
    private fun catchupStillOn(s: CatchupSession) = _catchup.value?.let { it.channel.key == s.channel.key && it.recordingId == null } == true &&
        playback.state.value.let { it.catchupTitle != null && it.channelKey == s.channel.key }

    /**
     * The waiting screen over the picture as it is now (kept and shown frozen: once the player
     * lets go of the stream, the video layer is left with it stretched to the whole screen on
     * channels that aren't 16:9, or black on some TVs), then [letGo], for a skip to [target] (ms
     * into [s]'s show). Kept as it is when the waiting screen is already up on black or on a kept
     * picture ([upBefore]: a second skip while loading). [reload]: what [letGo] does asks for the
     * replay again. False from [letGo]: nothing to wait for.
     */
    private fun overKeptPicture(s: CatchupSession, target: Long, upBefore: ReplayWait?, reload: Boolean, letGo: () -> Boolean) {
        pendingSeekMs = target
        seekJob = viewModelScope.launch {
            val up = _replayWait.value?.takeIf { it.channel.key == s.channel.key && !it.seeThrough } ?: upBefore
            val frozen = when {
                up != null -> up.frozen
                s.channel.drm != null -> null // protected: can't be copied
                else -> LiveVideoFrame.capture()
            }
            if (!catchupStillOn(s)) { pendingSeekMs = null; return@launch }
            val wait = ReplayWait(s.channel, frozen, instant = true)
            showReplayWait(wait, reload = reload)
            // On screen before the player lets go of the picture.
            awaitFrames(3)
            if (!catchupStillOn(s) || !letGo()) {
                pendingSeekMs = null
                clearReplayWait()
            } else if (!reload) {
                // Watched again from now that the player has let go: until then the point left
                // was still playing, which counted as "playing with no picture" and took the
                // screen down after 3 s whatever the picture was doing.
                showReplayWait(wait, reload = false)
            }
        }
    }

    /**
     * The replay's copy ran dry: it plays faster than the provider sends (see the playback
     * controller's copyStarved). Asked again from where it is, the way a skip past what's saved
     * is (the waiting screen over the picture kept, then a new request, which gets the provider's
     * fast start again): before, the picture stayed frozen until you skipped yourself. The new
     * copy starts at that very point (the controller waits for it). The show at that point, as
     * the replay may have run on into the next one. False when something of yours is on its way
     * (a skip, a replay picked): that goes on instead.
     */
    override fun onCatchupStarved(): Boolean {
        val s = _catchup.value ?: return false
        if (s.recordingId != null || catchupPickPending() || seekJob?.isActive == true || catchupZoneJob?.isActive == true) return false
        val pos = catchupPositionMs() ?: return false
        val absolute = s.program.startMs + pos
        val at = currentProgram(s.channel.key, absolute) ?: s.program
        val upBefore = _replayWait.value?.takeIf { it.channel.key == s.channel.key && !it.seeThrough }
        playback.cancelCatchupLead()
        overKeptPicture(s, pos, upBefore, reload = true) {
            val requestsBefore = playback.requests.value
            val asked = playCatchup(s.channel, at, absolute - at.startMs, fresh = false)
            asked && (catchupDeferred || playback.requests.value != requestsBefore)
        }
        return true
    }

    /** The replay's copy played to the end of what was saved, outside full screen too: on from there. */
    override fun onCatchupEnded(): Boolean = continueEndedCatchup()

    /**
     * A replay that freezes because its provider sends it slower than it plays, offered on a
     * lighter copy of the same channel from the same provider: [to] ("|FR| BEIN SPORTS 1 HD",
     * [quality] "HD") for [from] ("… FHD"), from the same point. Seen on PureTv: the FHD replays
     * came in at 0.2-0.4x real time and froze every few seconds, the HD ones of the same channels
     * at 30x. A little less picture, but no freezes.
     */
    data class LighterReplayOffer(val from: LiveChannel, val to: LiveChannel, val quality: String, val programStartMs: Long)

    private val _lighterOffer = MutableStateFlow<LighterReplayOffer?>(null)
    /** The offer up in full screen (OK switches, Back stays), or null. */
    val lighterOffer: StateFlow<LighterReplayOffer?> = _lighterOffer
    private var lighterOfferJob: kotlinx.coroutines.Job? = null
    /** Replays (channel key | show start) where the offer was turned down: not offered again. */
    private val lighterDeclined = HashSet<String>()
    /** Replays where no lighter copy was found, said once in the report. */
    private val lighterNoneSaid = HashSet<String>()

    init {
        // The offer goes with the replay it was for (another replay, another channel, live).
        // (Here, after the offer's own fields: the first value comes at once.)
        viewModelScope.launch {
            _catchup.collect { c ->
                val offer = _lighterOffer.value ?: return@collect
                if (c == null || c.recordingId != null || c.channel.key != offer.from.key) dismissLighterOffer()
            }
        }
    }

    override fun onCatchupSlow() {
        val s = _catchup.value ?: return
        if (s.recordingId != null || s.channel.stalkerRef != null) return
        if (playback.state.value.channelKey != s.channel.key) return
        val id = "${s.channel.key}|${s.program.startMs}"
        if (id in lighterDeclined) return
        // Turned down before on this channel: not offered again (its replays stay as they are).
        if (twinChoices[s.channel.key] == "") return
        // Still up: it stays as it is (its time starts again).
        val up = _lighterOffer.value?.takeIf { it.from.key == s.channel.key }
        val offer = up ?: run {
            val at = catchupPositionMs()?.let { s.program.startMs + it } ?: s.program.startMs
            val twin = lighterTwin(s.channel, at)
            if (twin == null) {
                if (lighterNoneSaid.add(id)) com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                    "Catch-up on ${s.channel.name}: too slow from this provider, and no lower-quality copy of the channel with a replay there"
                )
                return
            }
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Catch-up on ${s.channel.name}: too slow from this provider; offering ${twin.first.name} (${twin.second}) from the same point"
            )
            LighterReplayOffer(s.channel, twin.first, twin.second, s.program.startMs)
        }
        _lighterOffer.value = offer
        lighterOfferJob?.cancel()
        lighterOfferJob = viewModelScope.launch {
            delay(LIGHTER_OFFER_MS)
            if (_lighterOffer.value == offer) _lighterOffer.value = null
        }
    }

    /**
     * [ch] in a lower quality from the same playlist, with a replay at [atMs] (wall clock): the
     * best quality below [ch]'s ("HD" before "SD" for an "FHD" one), with its quality. Null when
     * [ch]'s name says no quality, or there's none. Other playlists aren't looked at: their
     * archive is another provider's, with its own times and gaps (and often none at all). Hidden
     * channels and groups count (the HD copies are often hidden); locked ones and other local
     * stations don't.
     */
    internal fun lighterTwin(ch: LiveChannel, atMs: Long): Pair<LiveChannel, String>? {
        val index = backupIndex ?: return null
        // The provider's own names (yours may have dropped the "FHD").
        val raw = repository.channels.value
        fun quality(c: LiveChannel): String? =
            backupQuality(raw.firstOrNull { it.key == c.key }?.name ?: c.name) ?: backupQuality(c.name)
        val own = quality(ch)
        if (qualityRank(own) < 2) return null
        val name = backupName(raw.firstOrNull { it.key == ch.key }?.name ?: ch.name)
        if (name.length < 2) return null
        val s = settings.value
        val locked = userState.value.lockedGroups
        val note = stationNote(ch.name)
        val now = System.currentTimeMillis()
        val candidates = index[name].orEmpty().asSequence()
            .filter { it.key != ch.key && it.sourceId == ch.sourceId && it.stalkerRef == null }
            .filter { CatchupUrlBuilder.isAvailable(it.catchup, atMs, now) }
            .filter { c -> val b = stationNote(c.name); note == null || b == null || note == b }
            .filter { !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(it.groupId, it.group, s, locked) }
            .map { it to quality(it) }
            .toList()
        return pickLighter(own, candidates)
    }

    /**
     * OK on the offer: the replay goes on from the same point on the lighter copy, and that
     * channel's replays play there from now on (see [chosenReplayCopy]).
     */
    fun acceptLighterReplay(): Boolean {
        val offer = _lighterOffer.value ?: return false
        dismissLighterOffer()
        val s = _catchup.value?.takeIf { it.channel.key == offer.from.key && it.recordingId == null } ?: return false
        rememberTwinChoice(offer.from.key, offer.to.key)
        return switchReplay(s, offer.to, offer.quality)
    }

    /** The replay [s] goes on from the same point on [to] (another copy of its channel). */
    private fun switchReplay(s: CatchupSession, to: LiveChannel, quality: String?): Boolean {
        val pos = catchupPositionMs() ?: return false
        val absolute = s.program.startMs + pos
        // The show at that point in its own guide, else in this one's (they share a guide on PureTv),
        // else the show it started on (a replay is asked by its times, not its title).
        fun showAt(key: String) = programs.value[key].orEmpty().firstOrNull { absolute >= it.startMs && absolute < it.stopMs }
        val at = showAt(to.key) ?: showAt(s.channel.key) ?: s.program
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Catch-up: switched from ${s.channel.name} to ${to.name}" + (quality?.let { " ($it)" } ?: "") +
                ", ${pos / 1000} s into \"${s.program.title}\""
        )
        return playCatchup(to, at, absolute - at.startMs, fresh = true, useChoice = false)
    }

    /**
     * The bar's backup button during a replay: the replay's channel first, then its other copies
     * from the same provider (any quality, best first) that have a replay at the point playing.
     * Other playlists aren't offered: their archive is another provider's, with its own times
     * and gaps (see [lighterTwin]). Empty when there are none.
     */
    fun replayCopies(): List<LiveChannel> {
        val s = _catchup.value?.takeIf { it.recordingId == null && it.channel.stalkerRef == null } ?: return emptyList()
        val index = backupIndex ?: return emptyList()
        // The provider's own names (yours may have dropped the "FHD").
        val raw = repository.channels.value.associateBy { it.key }
        val name = backupName(raw[s.channel.key]?.name ?: s.channel.name)
        if (name.length < 2) return emptyList()
        val at = catchupPositionMs()?.let { s.program.startMs + it } ?: s.program.startMs
        val now = System.currentTimeMillis()
        val st = settings.value
        val locked = userState.value.lockedGroups
        val note = stationNote(s.channel.name)
        val others = index[name].orEmpty().asSequence()
            .filter { it.key != s.channel.key && it.sourceId == s.channel.sourceId && it.stalkerRef == null }
            .filter { CatchupUrlBuilder.isAvailable(it.catchup, at, now) }
            .filter { c -> val b = stationNote(c.name); note == null || b == null || note == b }
            .filter { !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(it.groupId, it.group, st, locked) }
            .distinctBy { it.key }
            .sortedByDescending { qualityRank(backupQuality(raw[it.key]?.name ?: it.name) ?: backupQuality(it.name)) }
            .toList()
        return if (others.isEmpty()) emptyList() else listOf(s.channel) + others
    }

    /**
     * A copy picked in the replay's backup list: the replay goes on there from the same point,
     * and that channel's replays play there from now on. Picking back the copy whose replays went
     * to this one undoes that choice instead.
     */
    fun switchReplayTo(to: LiveChannel): Boolean {
        val s = _catchup.value?.takeIf { it.recordingId == null } ?: return false
        if (to.key == s.channel.key) return false
        if (twinChoices[to.key] == s.channel.key) rememberTwinChoice(to.key, null) else rememberTwinChoice(s.channel.key, to.key)
        dismissLighterOffer()
        val raw = repository.channels.value.firstOrNull { it.key == to.key }
        return switchReplay(s, to, backupQuality(raw?.name ?: to.name) ?: backupQuality(to.name))
    }

    /**
     * Per channel, the choice made on its replays (see LiveTvPreferences.catchupTwinChoices):
     * another copy's key, or "" (the lighter copy turned down). Read once at start.
     */
    private val twinChoices = java.util.concurrent.ConcurrentHashMap<String, String>()

    init {
        viewModelScope.launch { runCatching { prefs.catchupTwinChoices() }.getOrNull()?.let { twinChoices.putAll(it) } }
    }

    private fun rememberTwinChoice(channelKey: String, choice: String?) {
        if (choice == null) twinChoices.remove(channelKey) else twinChoices[channelKey] = choice
        viewModelScope.launch { runCatching { prefs.setCatchupTwinChoice(channelKey, choice) } }
    }

    /**
     * The copy chosen for [ch]'s replays, when it still is one: same provider, a replay at
     * [atMs], not locked. Null otherwise (the channel's own replay then plays).
     */
    private fun chosenReplayCopy(ch: LiveChannel, atMs: Long): LiveChannel? {
        val key = twinChoices[ch.key]?.takeIf { it.isNotEmpty() && it != ch.key } ?: return null
        val index = backupIndex ?: return null
        val rawName = repository.channels.value.firstOrNull { it.key == ch.key }?.name ?: ch.name
        val copy = index[backupName(rawName)].orEmpty().firstOrNull { it.key == key }
            ?: index[backupName(ch.name)].orEmpty().firstOrNull { it.key == key }
            ?: return null
        if (copy.sourceId != ch.sourceId || copy.stalkerRef != null) return null
        if (!CatchupUrlBuilder.isAvailable(copy.catchup, atMs, System.currentTimeMillis())) return null
        if (com.nuvio.tv.livetv.parental.ParentalControls.isLocked(copy.groupId, copy.group, settings.value, userState.value.lockedGroups)) return null
        return copy
    }

    /** Back on the offer: this replay stays as it is, and that channel isn't offered it again. */
    fun declineLighterReplay() {
        val offer = _lighterOffer.value ?: return
        lighterDeclined += "${offer.from.key}|${offer.programStartMs}"
        rememberTwinChoice(offer.from.key, "")
        // The show playing now too: the replay may have run on into the next one while the offer
        // was up, and its next freeze offered it again.
        _catchup.value?.takeIf { it.channel.key == offer.from.key }?.let { lighterDeclined += "${offer.from.key}|${it.program.startMs}" }
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up on ${offer.from.name}: stays as it is (${offer.to.name} turned down)")
        dismissLighterOffer()
    }

    private fun dismissLighterOffer() {
        lighterOfferJob?.cancel()
        lighterOfferJob = null
        _lighterOffer.value = null
    }

    /**
     * The replay reached the end of what it had (the window asked for, or a copy whose save
     * stopped early): a new one is asked for right where it is, unless that's within the last
     * minute (not in the archive yet). The show there, or the one it started on when the guide
     * has none at that time (before, the replay then stayed on its last picture).
     */
    /** Where (wall clock) the replay was last asked to carry on from after reaching its end. */
    private var continuedAtMs = Long.MIN_VALUE / 2

    private fun continueEndedCatchup(): Boolean {
        val s = _catchup.value ?: return false
        if (s.recordingId != null) return false
        // Already asked for, waiting for the time zone, or a skip of yours on its way (it asks
        // from its own point): let that finish. Before, a skip made over an ended replay was
        // asked of the provider twice, a few pictures apart.
        if (catchupZoneJob?.isActive == true || seekJob?.isActive == true) return true
        val pos = catchupPositionMs() ?: return false
        val absolute = s.program.startMs + pos
        if (absolute >= System.currentTimeMillis() - 60_000) return false
        // Asked from this very point already and nothing more came: not again and again.
        if (kotlin.math.abs(absolute - continuedAtMs) < 5_000) return false
        continuedAtMs = absolute
        // Past the end of its show: the show on at that time (the guide's, or the stretch that
        // stands in where the guide has none; a portal can't be asked for that one, and isn't).
        val at = if (absolute < s.program.stopMs) currentProgram(s.channel.key, absolute) ?: s.program
            else moveCatchupOn(s, absolute).program
        val requestsBefore = playback.requests.value
        val asked = playCatchup(s.channel, at, absolute - at.startMs, fresh = false)
        if (asked && playback.requests.value != requestsBefore) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: the replay reached the end of what it had; asking again from ${pos / 1000} s into \"${s.program.title}\"")
        }
        return asked
    }

    fun backToLive(channel: LiveChannel) {
        cancelPendingCatchup()
        _catchup.value = null
        playback.play(channel)
    }

    fun toggleFavorite(channel: LiveChannel) = viewModelScope.launch { prefs.toggleFavorite(channel.key) }
    fun moveFavorite(channel: LiveChannel, delta: Int) = viewModelScope.launch { prefs.moveFavorite(channel.key, delta) }

    /** A group's channels as the guide shows them (for Pick favorites from the group menu). */
    fun channelsInGroup(groupId: String): List<LiveChannel> =
        buildUi(displayChannels.value, userState.value, settings.value, groupId, "", true, exactGroup = true).channels

    /** Saves Pick favorites: of [inList], exactly [chosen] are favorites. */
    fun saveFavorites(inList: List<LiveChannel>, chosen: Set<String>) = viewModelScope.launch {
        prefs.setFavoritesIn(inList.map { it.key }, chosen)
    }
    fun hideChannel(channel: LiveChannel) = viewModelScope.launch { prefs.setChannelHidden(channel.key, true) }
    fun hideGroup(groupId: String) = viewModelScope.launch {
        // Favorites, Recently watched and All channels are switched off in the settings rather
        // than hidden like a playlist group (hiding them that way did nothing).
        when (groupId) {
            ChannelGroup.FAVORITES -> prefs.updateSettings { it.copy(showFavoritesGroup = false) }
            ChannelGroup.RECENT -> prefs.updateSettings { it.copy(showRecentGroup = false) }
            ChannelGroup.ALL -> prefs.updateSettings { it.copy(showAllChannelsGroup = false) }
            else -> prefs.setGroupHidden(groupId, true)
        }
        if (session.currentGroupId.value == groupId) selectGroup(uiState.value.defaultGroupId)
    }
    fun refresh() = repository.refreshAll(force = true)

    // ------------------------------------------------------------ per-channel EPG

    val epgSources: StateFlow<List<com.nuvio.tv.livetv.model.EpgSourceChannels>> = repository.epgSources
    /** Assign EPG's channel lists are being read (only when they weren't saved). */
    val epgListsLoading: StateFlow<Boolean> = repository.epgListsLoading
    /** Assign EPG opened: makes sure it has the guides' channel lists. */
    fun ensureEpgLists() = repository.ensureSourceLists()
    /** Assign EPG and the logo picker both closed: the guides' channel lists aren't kept in memory. */
    fun releaseEpgLists() = repository.releaseSourceLists()

    // ------------------------------------------------------------ home screen row

    /** One card in the home screen row: the channel, what's on now and what's next. */
    data class HomeRowEntry(val channel: LiveChannel, val now: EpgProgram?, val next: EpgProgram?)

    /**
     * The channels the home screen row shows (Favorites, Recently watched or one of your own
     * groups), loaded first at start-up so the row fills in straight away.
     */
    private val homeRowKeys: kotlinx.coroutines.flow.Flow<List<String>> =
        combine(displayChannels, userState, settings) { channels, user, s ->
            if (!s.homeRowEnabled || channels.isEmpty()) emptyList()
            else {
                val groupId = when (s.homeRowSource) {
                    "favorites", "" -> ChannelGroup.FAVORITES
                    "recent" -> ChannelGroup.RECENT
                    else -> s.homeRowSource
                }
                // Every channel in the group (no limit setting any more), up to a sane maximum.
                val limit = 200
                buildUi(channels, user, s, groupId, "", true, exactGroup = true).channels.take(limit).map { it.key }
            }
        }.flowOn(Dispatchers.Default).distinctUntilChanged()

    init {
        viewModelScope.launch {
            combine(
                // Only the first 400 are used: don't list every channel of a huge playlist.
                uiState.map { it.channels.take(400).map { c -> c.key } }.distinctUntilChanged(),
                userState.map { it.favorites }.distinctUntilChanged(),
                homeRowKeys
            ) { a, b, c -> c + b + a }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .collectLatest { keys ->
                    delay(1_500)
                    if (keys.isNotEmpty()) repository.rememberPriority(keys)
                }
        }
        // The group you open: its listings straight away, if they aren't loaded yet.
        viewModelScope.launch {
            uiState.map { it.channels.take(400).map { c -> c.key } }.distinctUntilChanged()
                .flowOn(Dispatchers.Default).collect { keys ->
                repository.loadChannelsNow(keys)
            }
        }
    }

    init {
        // Posters for what's on now in the group on screen, fetched quietly one at a time in the
        // background, so they're already there as you move through the guide.
        viewModelScope.launch {
            uiState.map { it.channels.take(40) }.distinctUntilChanged().collectLatest { channels ->
                delay(2_000)
                if (!settings.value.showPosters) return@collectLatest
                for (ch in channels) {
                    // Never while the video is full screen: that's when it needs the box most.
                    LiveTvFullscreen.active.first { !it }
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                    val nowMs = System.currentTimeMillis()
                    val p = programs.value[ch.key]?.firstOrNull { nowMs >= it.startMs && nowMs < it.stopMs }
                    if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(ch, p)) {
                        runCatching { channelPoster(ch, p, urgent = false) }
                        continue
                    }
                    if (p == null || com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(p.title)) continue
                    runCatching { posterFor(p.title, p, ch, urgent = false) }
                }
            }
        }
    }

    /** Guide scrolled ahead or back: load those hours from the guide database if needed. */
    fun ensureGuideRange(fromMs: Long, toMs: Long, channelKeys: List<String>) {
        val shift = settings.value.epgOffsetMinutes * 60_000L
        repository.ensureRange(fromMs - shift, toMs - shift, channelKeys)
    }

    /**
     * Every airing of a show in the guide: from as far back as catch-up or the past kept goes, to
     * the guide's last day. (channel, show) pairs, soonest first, with the guide's time shift.
     */
    suspend fun searchGuideAirings(query: String, channels: List<LiveChannel>, nowMs: Long): List<Pair<LiveChannel, EpgProgram>> {
        val s = settings.value
        val shift = s.epgOffsetMinutes * 60_000L
        val byKey = channels.associateBy { it.key }
        val from = nowMs - s.epgPastHours.coerceAtLeast(1) * 3_600_000L - shift
        val to = nowMs + s.epgFutureDays.coerceAtLeast(1) * 24 * 3_600_000L - shift
        return repository.searchAirings(query, channels.map { it.key }, from, to, limit = 150).mapNotNull { (key, p) ->
            val ch = byKey[key] ?: return@mapNotNull null
            ch to if (shift == 0L) p else p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift)
        }
    }

    suspend fun searchUpcomingGuide(query: String, channelKeys: List<String>, nowMs: Long, windowMs: Long): Map<String, EpgProgram> {
        val shift = settings.value.epgOffsetMinutes * 60_000L
        val found = repository.searchListings(query, channelKeys, nowMs - shift, nowMs + windowMs - shift)
        return if (shift == 0L) found else found.mapValues { (_, p) -> p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift) }
    }
    /** The group on screen: its listings for every day the guide keeps (see the repository). */
    fun ensureGroupFullRange(channelKeys: List<String>) = repository.ensureFullRange(channelKeys)
    /** Changes when the guide's days ahead need asking for again (see the repository). */
    val guideGeneration: StateFlow<Int> = repository.guideGeneration

    /** A channel's full schedule (overlay mode's days, catch-up). */
    fun ensureChannelSchedule(channelKey: String) {
        repository.ensureChannelSchedule(channelKey)
        displayChannels.value.firstOrNull { it.key == channelKey }?.let { repository.loadXtreamArchive(listOf(it)) }
    }

    fun ensureSchedulePreview(channelKey: String) = repository.ensureSchedulePreview(channelKey)
    fun releaseScheduleViewport() = repository.releaseScheduleViewport()

    /** Past listings from the Xtream catch-up archive for these channels (browsing back). */
    fun loadCatchupArchive(channels: List<LiveChannel>) = repository.loadXtreamArchive(channels)

    /** Listings from the Xtream API for channels the guide file has nothing for. */
    fun loadMissingListings(channels: List<LiveChannel>) = repository.loadXtreamArchive(channels, missingOnly = true)

    /** Assign EPG: make sure the full guide-channel lists are loaded (the saved guide skips them). */
    fun ensureEpgDetails() = repository.ensureEpgDetails()
    val epgAutoMatches: StateFlow<Map<String, com.nuvio.tv.livetv.model.EpgAssignment>> = repository.autoMatches

    /** Assign EPG changes waiting to be applied (all at once, when the panel closes). */
    @Volatile private var epgChangesPending = false

    /** What changed in Assign EPG since the last commit: channel key -> new guide (null = automatic). */
    private val pendingEpg = HashMap<String, com.nuvio.tv.livetv.model.EpgAssignment?>()

    private fun notePendingEpg(key: String, a: com.nuvio.tv.livetv.model.EpgAssignment?) {
        synchronized(pendingEpg) { pendingEpg[key] = a }
        epgChangesPending = true
        scheduleEpgCommit()
    }

    fun setChannelEpg(channel: LiveChannel, sourceId: String, xmltvId: String) = viewModelScope.launch {
        val a = com.nuvio.tv.livetv.model.EpgAssignment(sourceId, xmltvId)
        prefs.setEpgOverride(channel.key, a)
        notePendingEpg(channel.key, a)
    }

    private var epgCommitJob: kotlinx.coroutines.Job? = null

    /**
     * Applies Assign EPG changes a moment after the last one, so the guide shows them while the
     * panel is still open (they used to wait for the panel to close, which looked like nothing
     * happened). Several quick changes in a row still mean one rebuild.
     */
    private fun scheduleEpgCommit() {
        epgCommitJob?.cancel()
        epgCommitJob = viewModelScope.launch {
            delay(1_500)
            commitEpgChanges()
        }
    }

    /**
     * Applies the Assign EPG changes in one go. Rebuilding the guide after every single change
     * made assigning many channels slow; now it happens once, when you close the panel.
     */
    fun commitEpgChanges() {
        if (!epgChangesPending) return
        epgChangesPending = false
        val changes = synchronized(pendingEpg) { HashMap(pendingEpg).also { pendingEpg.clear() } }
        // Only the changed channels are updated (see applyEpgChanges); full re-match otherwise.
        if (changes.isEmpty()) repository.rematchEpg() else repository.applyEpgChanges(changes)
    }

    override fun onCleared() {
        hooks.unregister(this)
        commitEpgChanges()
        super.onCleared()
    }

    /** Re-downloads every guide and rebuilds the assignable channel lists. */
    fun fullEpgScan() = repository.refreshEpgOnly()

    fun resetChannelEpg(channel: LiveChannel) = viewModelScope.launch {
        prefs.setEpgOverride(channel.key, null)
        notePendingEpg(channel.key, null)
    }

    /**
     * "Unassign" in Assign EPG: the channel shows no guide at all (it used to only undo a
     * hand-picked guide, so automatically matched channels didn't change). Pressed again on an
     * unassigned channel, it goes back to automatic matching.
     */
    fun unassignChannelEpg(channel: LiveChannel) = viewModelScope.launch {
        val cur = prefs.userState.first().epgOverrides[channel.key]
        val next = if (cur?.isNone == true) null else com.nuvio.tv.livetv.model.EpgAssignment.None
        prefs.setEpgOverride(channel.key, next)
        notePendingEpg(channel.key, next)
    }

    /** The poster Nuvio's catalogs would show for this program, or null if there's no good match. */
    suspend fun posterFor(
        programTitle: String,
        program: EpgProgram? = null,
        channel: LiveChannel? = null,
        /** The show on screen (fast lane); false for fetching ahead of time (slow lane). */
        urgent: Boolean = true
    ): String? = if (!settings.value.showPosters) null // "Show posters" off: logo only, no lookups
    // Sports: the channel's logo (game titles found random films and shows).
    else if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) null
    else if (channel != null && com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(channel, program)) {
        // A 24/7 channel whose "listing" is just the channel ("24/7 South Park" all day, or no
        // guide at all): the show's poster, by the channel's name.
        channelPoster(channel, program, urgent)
    } else {
        // Details (year, cast, description) sharpen the match; fetch them if not loaded yet.
        val full = if (program != null && channel != null) details(channel.key, program) else program
        posterResolver.posterFor(
            programTitle,
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(full, channel),
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(
                year = full?.year,
                people = full?.people.orEmpty(),
                description = full?.description
            ),
            urgent = urgent
        ) ?: channel?.let { channelPoster(it, urgent = urgent) } // 24/7 channel, episode not found: the show's poster
    }

    /**
     * The poster for a recording playing here, found the way Recordings finds it: from the
     * recording's own title, description and episode (not as a channel with no guide), and
     * none for sports (the channel's logo, as in Recordings).
     */
    suspend fun recordingPosterFor(session: CatchupSession): String? {
        session.recordingPoster?.let { return it }
        if (!settings.value.showPosters) return null
        val program = session.program
        if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(session.channel.name, program.title)) return null
        return posterResolver.posterFor(
            program.title,
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(program, null),
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(description = program.description),
            urgent = true
        )
    }

    // ------------------------------------------------------------ show details on demand

    private val detailCache = com.nuvio.tv.livetv.data.boundedCache<String, EpgProgram>(800)

    /**
     * A show with its full details (description, cast, category, year). The guide keeps only
     * the short form of every listing in memory (much faster to load); the details of the show
     * you're looking at are fetched here, once, and remembered.
     */
    suspend fun details(channelKey: String, program: EpgProgram): EpgProgram {
        if (!repository.lightPrograms || program.description != null || program.people.isNotEmpty()) return program
        // The title in the key: after a guide update another show can sit at that time, and the
        // one remembered (its title and description) came back in its place until a restart.
        val key = "$channelKey|${program.startMs}|${program.title}"
        detailCache[key]?.let { return it }
        val shift = settings.value.epgOffsetMinutes * 60_000L
        val full = repository.programDetails(channelKey, program.startMs - shift) ?: return program
        // A guide update since this listing was read can have put another show at that time:
        // its description must not go under this show's title.
        if (!full.title.trim().equals(program.title.trim(), ignoreCase = true)) return program
        val merged = program.copy(
            description = full.description,
            category = full.category,
            year = full.year,
            people = full.people,
            episode = program.episode ?: full.episode,
            icon = program.icon ?: full.icon
        )
        detailCache[key] = merged
        return merged
    }

    // ------------------------------------------------------------ 24/7 channels

    /**
     * For 24/7 channels (one show, or one star's films, all day, usually with no guide): what
     * the channel plays, from your addons, by the channel's name. "24/7 Seinfeld" -> Seinfeld's
     * description. Only for channels marked 24/7 (in the name or group), never for others.
     * If the channel's name finds nothing, the name of its one long listing is tried
     * ("24/7 South Park" as the show's title), then the playlist's original channel name.
     */
    suspend fun channelAbout(channel: LiveChannel, programTitle: String? = null, urgent: Boolean = true): com.nuvio.tv.domain.model.MetaPreview? {
        if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)) return null
        val names = showNames247(channel, programTitle)
        // TMDB first: it knows shows, film series, actors and films by name.
        matcher247.match(channel, names)?.let { return it.toMeta() }
        for (name in names) posterResolver.aboutTitle(name, urgent)?.let { return it }
        return null
    }

    /** The names a 24/7 channel's show can be found by, best first ("24/7: Seinfeld" -> "Seinfeld"). */
    private fun showNames247(channel: LiveChannel, programTitle: String?): List<String> =
        listOfNotNull(channel.name, programTitle?.takeIf { !LiveTvRepository.isPlaceholderTitle(it) }, channel.tvgName)
            .map { com.nuvio.tv.livetv.data.LiveTvPosterResolver.showNameOf(it) }
            // "Netflix Drama", "Horror Movies": only a genre, so no show or film to look up.
            .filter { it.length >= 2 && !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isGenericName(it) }
            .distinctBy { LiveTvRepository.normalize(it) }

    /**
     * A 24/7 channel's show poster, or null for other channels. The cleaned-up channel name goes
     * through the same poster lookup as every other show in the guide (saved on the TV once
     * found, the same limits on how much runs at once); the other names are only tried if that
     * finds nothing.
     */
    suspend fun channelPoster(channel: LiveChannel, program: EpgProgram? = null, urgent: Boolean = true): String? {
        if (!settings.value.showPosters) return null
        if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) return null
        if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)) return null
        // TMDB first (a show, a film series' collection cover, an actor's photo or a film);
        // your addons' catalogs if TMDB has nothing by that name.
        matcher247.match(channel, showNames247(channel, program?.title))?.let { return it.poster }
        val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.TypeHint(
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES,
            strong = false,
            weight = com.nuvio.tv.livetv.data.LiveTvPosterResolver.SHOW_247_WEIGHT
        )
        for (name in showNames247(channel, program?.title)) {
            posterResolver.posterFor(name, hint, com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(), urgent)?.let { return it }
        }
        return null
    }

    /**
     * Find & stream in Nuvio: the movie or series this show clearly is in your addons' catalogs
     * ([onTitle]: its page opens, on the episode when the guide gives it), else Nuvio's search
     * for it ([onSearch], as before). Games and other sports events always go to search.
     */
    fun findInNuvio(program: EpgProgram, channel: LiveChannel?, onTitle: (NuvioTitle) -> Unit, onSearch: (String) -> Unit) {
        val searchTitle = com.nuvio.tv.livetv.data.LiveTvPosterResolver.searchTitleFor(program, channel)
        if (LiveTvRepository.isPlaceholderTitle(program.title) ||
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) { onSearch(searchTitle); return }
        viewModelScope.launch {
            val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(program, channel)
            com.nuvio.tv.livetv.record.LiveTvNotice.show(LiveTvTexts.trf("Finding \"{0}\" in Nuvio…", titleMarks(program.title).title))
            val looking = com.nuvio.tv.livetv.record.LiveTvNotice.current.value
            val hit = try {
                withTimeoutOrNull(6_000) {
                    runCatching { posterResolver.titleFor(program.title, hint, urgent = true) }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                }
            } finally {
                looking?.let { com.nuvio.tv.livetv.record.LiveTvNotice.clear(it) }
            }
            if (hit == null || hit.meta.id.isBlank()) { onSearch(searchTitle); return@launch }
            val type = hit.meta.rawType.ifBlank { hit.type }
            val series = !type.equals("movie", ignoreCase = true)
            val ep = if (series) guideSeasonEpisode(program.episode, program.title) else null
            onTitle(NuvioTitle(hit.meta.id, type, hit.addonBaseUrl, ep?.first, ep?.second))
        }
    }

    /** Remembers which channels to fill in first next time (the group on screen, favorites). */
    fun rememberPriority(keys: List<String>) = repository.rememberPriority(keys)

    // ------------------------------------------------------------ channel management

    fun renameChannel(channel: LiveChannel, name: String?) = viewModelScope.launch {
        val original = repository.channels.value.firstOrNull { it.key == channel.key }?.name
        prefs.setChannelName(channel.key, name?.takeIf { it.isNotBlank() && it != original })
    }

    /** "Change Logo": the logo picked for [channel] (null: back to its own). */
    fun setChannelLogo(channel: LiveChannel, url: String?) = viewModelScope.launch {
        prefs.setChannelLogo(channel.key, url)
    }

    /** Whether [channel] has a logo picked with "Change Logo". */
    fun hasPickedLogo(channel: LiveChannel): Boolean = channel.key in userState.value.channelLogos

    /**
     * Logos for [channel], closest first: the same channel in your other playlists, your guides,
     * then the two logo libraries (their lists are fetched here, the first time, and kept a
     * week). [query]: what was typed in Search, instead of the channel's own name.
     */
    suspend fun logoChoices(
        context: android.content.Context,
        channel: LiveChannel,
        query: String,
        withLibrary: Boolean
    ): List<com.nuvio.tv.livetv.data.LogoChoice> = kotlinx.coroutines.withContext(Dispatchers.Default) {
        // Names without tags ("US: ESPN ᴿᴬᵂ" is ESPN), so they match the libraries' names.
        val clean: (String) -> String = { com.nuvio.tv.livetv.data.ChannelNameCleaner.clean(it) }
        val norm: (String) -> String = { com.nuvio.tv.livetv.data.LiveTvRepository.normalize(clean(it)) }
        val off = settings.value.logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val original = repository.channels.value.firstOrNull { it.key == channel.key }?.name
        val targets = listOfNotNull(
            norm(channel.name),
            com.nuvio.tv.livetv.data.LiveTvRepository.normalize(channel.name),
            channel.tvgName?.let { norm(it) },
            channel.tvgId?.let { com.nuvio.tv.livetv.data.LiveTvRepository.idName(it) },
            original?.let { norm(it) }
        ).filter { it.length >= 2 }.distinct()
        val words = clean(query).lowercase().split(Regex("\\s+")).map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        fun score(key: String): Int {
            if (key.isEmpty()) return 0
            if (words.isNotEmpty()) return if (words.all { key.contains(it) }) 50 + (if (key in targets) 50 else 0) - (key.length / 8) else 0
            var best = 0
            for (t in targets) {
                val sc = when {
                    key == t -> 100
                    (key.startsWith(t) || t.startsWith(key)) && minOf(key.length, t.length) >= 3 ->
                        70 - kotlin.math.abs(key.length - t.length).coerceAtMost(30)
                    t.length >= 4 && key.contains(t) -> 35
                    else -> 0
                }
                if (sc > best) best = sc
            }
            return best
        }
        val out = ArrayList<com.nuvio.tv.livetv.data.LogoChoice>()
        val seen = HashSet<String>()
        fun add(url: String?, name: String, from: String, group: Int, sc: Int) {
            val u = url?.trim()
            if (u.isNullOrEmpty() || sc <= 0 || !seen.add(u)) return
            out += com.nuvio.tv.livetv.data.LogoChoice(u, name, from, group, sc)
        }
        // Your other playlists (and other copies of this channel in the same one).
        if ("playlists" !in off) repository.channels.value.asSequence()
            .filter { it.key != channel.key && !it.logo.isNullOrBlank() }
            .map { it to maxOf(score(norm(it.name)), it.tvgName?.let { n -> score(norm(n)) } ?: 0) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(40)
            .forEach { (c, sc) -> add(c.logo, c.name, c.sourceName, com.nuvio.tv.livetv.data.LogoChoice.PLAYLISTS, sc) }
        // Your guides.
        if ("guides" !in off) repository.epgSources.value.forEach { src ->
            src.channels.asSequence()
                .filter { !it.icon.isNullOrBlank() }
                .map { e -> e to maxOf(score(com.nuvio.tv.livetv.data.LiveTvRepository.idName(e.id)), e.names.maxOfOrNull { score(norm(it)) } ?: 0) }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(25)
                .forEach { (e, sc) -> add(e.icon, e.displayName, src.name, com.nuvio.tv.livetv.data.LogoChoice.GUIDES, sc) }
        }
        // A 24/7 channel (or a search): the show's or film's own title logos from TMDB, first.
        val is247 = com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)
        if (withLibrary && "tmdb" !in off && (is247 || words.isNotEmpty())) {
            val name = clean(query).ifBlank { LiveTvSearchBridge.cleanTitle(clean(channel.name)).trim() }
            runCatching { com.nuvio.tv.livetv.data.TmdbLogos.find(name) }.getOrDefault(emptyList())
                .forEach { add(it.url, it.name, it.from, it.group, it.score) }
        }
        // The libraries.
        if (withLibrary && !("tv-logos" in off && "iptv-org" in off)) {
            com.nuvio.tv.livetv.data.LogoLibrary.entries(context, skip = off).asSequence()
                .map { it to score(it.key) }
                .filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<com.nuvio.tv.livetv.data.LogoLibrary.Entry, Int>> { it.second }.thenBy { if (it.first.from == "tv-logos") 0 else 1 })
                .take(80)
                .forEach { (e, sc) -> add(e.url, e.label, e.from, com.nuvio.tv.livetv.data.LogoChoice.LIBRARY, sc) }
        }
        // The logo libraries first (clean, consistent logos), TMDB's title logos leading for 24/7
        // channels; the logos your own playlists and guides already use always at the bottom.
        val order = if (is247) listOf(com.nuvio.tv.livetv.data.LogoChoice.TMDB, 2, 0, 1) else listOf(2, com.nuvio.tv.livetv.data.LogoChoice.TMDB, 0, 1)
        out.sortedWith(compareBy<com.nuvio.tv.livetv.data.LogoChoice>({ order.indexOf(it.group) }, { -it.score }))
    }

    fun setChannelNumber(channel: LiveChannel, number: Int?) = viewModelScope.launch {
        val original = repository.channels.value.firstOrNull { it.key == channel.key }?.number
        prefs.setChannelNumber(channel.key, number?.takeIf { it != original })
    }

    fun renameGroup(groupId: String, name: String?) = viewModelScope.launch { prefs.setGroupName(groupId, name) }

    /** Playlist id -> name, for the playlist headings in the group list. */
    val playlistNames: StateFlow<Map<String, String>> = prefs.playlists
        .map { list -> list.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Add-on channel lists (id → whether guide matching by name is on), for their heading's menu. */
    val addonPlaylists: StateFlow<Map<String, Boolean>> = prefs.playlists
        .map { list -> list.filter { it.isAddon }.associate { it.id to it.guideNameMatch } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun setGuideNameMatch(playlistId: String, on: Boolean) = viewModelScope.launch { repository.setGuideNameMatch(playlistId, on) }

    fun updatePlaylistNow(playlistId: String) = repository.updatePlaylistNow(playlistId)

    fun renamePlaylist(playlistId: String, name: String) = viewModelScope.launch { repository.renamePlaylist(playlistId, name) }

    /** Playlists folded away in the group list (saved, so they stay folded next time). */
    val collapsedPlaylists = session.collapsedPlaylists

    fun togglePlaylistCollapsed(id: String) {
        val cur = session.collapsedPlaylists.value
        val next = if (id in cur) cur - id else cur + id
        session.collapsedPlaylists.value = next
        viewModelScope.launch { prefs.setCollapsedPlaylists(next) }
    }

    /** Saves the whole group order at once (Reorder groups). */
    fun saveGroupOrder(ids: List<String>) {
        // Reordering by hand means "my order" from now on.
        if (settings.value.groupSort != "custom") viewModelScope.launch { prefs.updateSettings { it.copy(groupSort = "custom") } }
        if (ids.isEmpty()) return
        viewModelScope.launch { prefs.moveGroup(ids.first(), 0, ids) }
    }

    fun moveGroup(groupId: String, delta: Int) {
        viewModelScope.launch { prefs.moveGroup(groupId, delta, uiState.value.orderableGroupIds) }
    }

    fun createGroupWith(name: String, channel: LiveChannel?) = viewModelScope.launch {
        val id = prefs.createCustomGroup(name)
        channel?.let { prefs.addToCustomGroup(id, it.key) }
    }

    /** Groups that several channels can be copied to: yours and the playlist's, not the special ones. */
    fun bulkCopyTargets(): List<ChannelGroup> = uiState.value.groups.filter { !it.special }

    /**
     * Copies all of [channels] into [groupId] (one of yours, or a playlist group) in one go.
     * Channels already in that group are skipped. Returns how many were added.
     */
    fun copyChannelsToGroup(groupId: String, channels: List<LiveChannel>): Int {
        val user = userState.value
        val isCustom = groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)
        val already: Set<String> = if (isCustom) user.customGroups.firstOrNull { it.id == groupId }?.channelKeys.orEmpty().toSet()
            else user.channelCopies[groupId].orEmpty().toSet()
        val fresh = channels.filter { it.key !in already && (isCustom || it.groupId != groupId) }.distinctBy { it.key }
        if (fresh.isEmpty()) return 0
        viewModelScope.launch {
            if (isCustom) prefs.addManyToCustomGroup(groupId, fresh.map { it.key })
            else prefs.copyChannels(groupId, fresh.map { it.key })
        }
        return fresh.size
    }

    /** Makes a new group of your own holding all of [channels]. */
    fun createGroupWithChannels(name: String, channels: List<LiveChannel>) = viewModelScope.launch {
        val id = prefs.createCustomGroup(name)
        prefs.addManyToCustomGroup(id, channels.map { it.key })
    }

    fun addToGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch { prefs.addToCustomGroup(groupId, channel.key) }
    fun removeFromGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch { prefs.removeFromCustomGroup(groupId, channel.key) }
    fun moveInGroup(groupId: String, channel: LiveChannel, delta: Int) = viewModelScope.launch {
        prefs.moveInCustomGroup(groupId, channel.key, delta)
    }

    fun deleteGroup(groupId: String) = viewModelScope.launch {
        prefs.deleteCustomGroup(groupId)
        if (session.currentGroupId.value == groupId) selectGroup(uiState.value.defaultGroupId)
    }

    fun channelByKey(key: String?): LiveChannel? =
        key?.let { k -> channelKeyLookup.find(displayChannels.value, k) ?: playback.playingChannel?.takeIf { it.key == k } }

    /**
     * The channel as the current group shows it, for on-screen labels: with "Number channels
     * 1, 2, 3… in each group" on, its number in that group (as in the guide), not the playlist's.
     */
    fun shownChannel(key: String?): LiveChannel? =
        key?.let { k -> uiState.value.channels.firstOrNull { it.key == k } } ?: channelByKey(key)

    // ------------------------------------------------------------ recording

    val schedules = scheduler.schedules
    val seriesRules = scheduler.series

    /** Record a show from the guide (or cancel it if it's already set). */
    fun toggleScheduled(channel: LiveChannel, program: EpgProgram, onResult: (String) -> Unit = com.nuvio.tv.livetv.record.LiveTvNotice::show) {
        if (scheduler.isScheduled(channel.key, program)) {
            scheduler.cancel(channel.key, program.startMs)
            onResult("Recording cancelled")
            return
        }
        // On now, on a channel without catch-up: record it now (sharing the connection if you're
        // watching it). With catch-up, the whole show is saved from catch-up after it ends.
        val now = System.currentTimeMillis()
        if (channel.catchup == null && now >= program.startMs && now < program.stopMs && recorder.activeFor(channel.key) == null) {
            if (LiveTvRepository.isPlaceholderTitle(program.title)) toggleRecording(channel, onResult)
            else startRecording(channel, program.stopMs + settings.value.recordPostMinutes.coerceAtLeast(0) * 60_000L, program, onResult)
            return
        }
        onResult(scheduler.add(channel, program))
    }

    /** Record every airing of this show on this channel (or stop that). Returns a message. */
    fun toggleSeries(channel: LiveChannel, program: EpgProgram, newOnly: Boolean = false): String {
        scheduler.seriesFor(channel.key, titleMarks(program.title).title)?.let {
            scheduler.removeSeries(it.id)
            return LiveTvTexts.trf("Stopped recording \"{0}\"", it.title)
        }
        return scheduler.addSeries(channel, program, newOnly)
    }

    fun isSeries(channel: LiveChannel, program: EpgProgram): Boolean =
        scheduler.seriesFor(channel.key, titleMarks(program.title).title) != null

    /** Every recording (for the REC marks in the guide and the player). */
    val recordings = recorder.recordings

    /**
     * Record the show on now on [channel] (or stop the recording running on it). Recording
     * starts from now and runs to 5 minutes past the show's end (an hour with no guide). If
     * you're watching this channel, you carry on watching from the recording, so one connection
     * to the provider does both. Reports preparation and completion without blocking the UI.
     */
    fun toggleRecording(channel: LiveChannel, onResult: (String) -> Unit = com.nuvio.tv.livetv.record.LiveTvNotice::show) {
        recorder.activeFor(channel.key)?.let { running ->
            recorder.stop(running.id)
            onResult("Recording stopped. It's in Recordings.")
            return
        }
        startRecording(channel, showEndStopMs(channel) ?: (System.currentTimeMillis() + 60 * 60_000L), onResult)
    }

    /** When "until the show ends" stops: the show on now's end plus Keep Recording After. Null with no listing. */
    fun showEndStopMs(channel: LiveChannel): Long? {
        val now = System.currentTimeMillis()
        val show = currentProgram(channel.key, now)?.takeIf { !LiveTvRepository.isPlaceholderTitle(it.title) } ?: return null
        if (show.stopMs <= now) return null
        return show.stopMs + settings.value.recordPostMinutes.coerceAtLeast(0) * 60_000L
    }

    /**
     * Starts recording the channel from now, stopping at [stopAtMs]; null records until it's
     * stopped by hand (with a safety stop after [UNTIL_STOPPED_MAX_MS], so a forgotten one can't
     * fill the drive). Storage preparation runs before the player lets go of its connection.
     */
    private val startingRecordings = HashSet<String>()

    fun startRecording(channel: LiveChannel, stopAtMs: Long?, onResult: (String) -> Unit) {
        val show = currentProgram(channel.key, System.currentTimeMillis())?.takeIf { !LiveTvRepository.isPlaceholderTitle(it.title) }
        startRecording(channel, stopAtMs, show, onResult)
    }

    private fun startRecording(channel: LiveChannel, stopAtMs: Long?, show: EpgProgram?, onResult: (String) -> Unit) {
        recorder.activeFor(channel.key)?.let { onResult("This channel is already recording"); return }
        if (!startingRecordings.add(channel.key)) { onResult("This recording is starting"); return }
        val now = System.currentTimeMillis()
        val guideOffsetMs = settings.value.epgOffsetMinutes * 60_000L
        val untilStopped = stopAtMs == null
        val stopAt = (stopAtMs ?: (now + UNTIL_STOPPED_MAX_MS)).coerceAtLeast(now + 60_000L)
        val title = show?.title?.let { titleMarks(it).title } ?: channel.name
        // Roughly 2 GB an hour in HD: say so if it may not fit (an hour's worth when it has no end).
        val needed = ((if (untilStopped) 60 * 60_000L else stopAt - now) / 3_600_000.0) * 2.0 * 1024 * 1024 * 1024
        onResult(LiveTvTexts.trf("Starting recording \"{0}\"", title))
        viewModelScope.launch {
            val request = coroutineContext.job
            var prepared: com.nuvio.tv.livetv.record.LiveTvRecorder.PreparedStorage? = null
            var handedOver = false
            try {
                val full = show?.withRecordingGuideDetails(guideOffsetMs) { repository.recordingProgramDetails(channel.key, it) }
                var freeBytes = Long.MAX_VALUE
                withContext(Dispatchers.IO) {
                    // Keep the preparation reference even if cancellation happens on dispatch back.
                    prepared = recorder.prepareStorage(title)
                    freeBytes = recorder.freeBytes()
                }
                val storage = checkNotNull(prepared)
                // The user may have changed channels while a sleeping USB drive woke up.
                val watching = storage.hasSpace && playback.playingChannel?.key == channel.key &&
                    playback.state.value.catchupTitle == null && recorder.activeFor(channel.key) == null
                val url = playback.liveUrlFor(channel)
                // Once the connection is handed over, finish committing it even if this screen
                // closes. Before that point, cancellation leaves live playback untouched.
                withContext(NonCancellable) {
                    if (watching) { playback.handOverForRecording(); handedOver = true }
                    val rec = withContext(Dispatchers.IO) {
                        recorder.start(
                            channel = channel, url = url, title = title,
                            episode = full?.episode, description = full?.description,
                            programStartMs = show?.startMs ?: 0L, programStopMs = show?.stopMs ?: 0L,
                            stopAtMs = stopAt, startDelayMs = if (watching) 1_500L else 0L,
                            preparedStorage = storage,
                        )
                    }
                    if (request.isActive && handedOver && playback.playingChannel?.key == channel.key && playback.state.value.catchupTitle == null) {
                        if (rec.isRecording) playback.playFromRecording(recorder.playlistFile(rec))
                        else playback.resumeAfterRecordingFailure()
                    }
                    val until = if (untilStopped) "you stop it".tr() else formatClock(stopAt, settings.value.use24HourClock)
                    if (request.isActive) onResult(when {
                        !rec.isRecording -> rec.problem?.let { com.nuvio.tv.livetv.record.recordingProblemText(it) } ?: "The recording could not start".tr()
                        freeBytes < needed -> LiveTvTexts.trf("Recording \"{0}\" until {1}. Storage is low, so it may stop early.", title, until)
                        else -> LiveTvTexts.trf("Recording \"{0}\" until {1}", title, until)
                    })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (request.isActive) {
                    if (handedOver && recorder.activeFor(channel.key) == null && playback.playingChannel?.key == channel.key) playback.resumeAfterRecordingFailure()
                    onResult(LiveTvTexts.trf("Couldn't start recording \"{0}\": {1}", title, failure.message ?: "storage unavailable".tr()))
                }
            } finally {
                startingRecordings.remove(channel.key)
                withContext(NonCancellable + Dispatchers.IO) { prepared?.let(recorder::discardPreparedStorage) }
            }
        }
    }

    fun currentProgram(channelKey: String, at: Long = _now.value): EpgProgram? =
        programs.value[channelKey]?.firstOrNull { at >= it.startMs && at < it.stopMs }

    fun nextProgram(channelKey: String, at: Long = _now.value): EpgProgram? =
        programs.value[channelKey]?.firstOrNull { it.startMs >= at }

    /** Channel list used for up/down zapping in the full-screen player. */
    fun zapList(): List<LiveChannel> {
        val ui = uiState.value
        return if (settings.value.zapMode == ZapMode.ALL || ui.channels.isEmpty()) ui.allRows?.channels ?: ui.allVisibleChannels else ui.channels
    }

    fun zap(currentKey: String?, direction: Int): LiveChannel? {
        val list = zapList()
        if (list.isEmpty()) return null
        val dir = if (settings.value.reverseZap) -direction else direction
        val ui = uiState.value
        val key = ui.rowKey(currentKey, if (settings.value.zapMode == ZapMode.ALL || ui.channels.isEmpty()) ui.allRows else ui.selectedRows)
        val idx = list.indexOfFirst { it.key == key }
        val next = if (idx < 0) 0 else Math.floorMod(idx + dir, list.size)
        return list[next]
    }

    /** The channel with this number, looking in the current group first (numbers can repeat). */
    fun channelByNumber(number: Int): LiveChannel? =
        uiState.value.channels.firstOrNull { it.number == number }
            ?: uiState.value.allVisibleChannels.firstOrNull { it.number == number }

    // ------------------------------------------------------------ reorder / copy

    /**
     * Groups you can reorder: not Search or Recently watched (that one follows what you watch),
     * and only with Playlist order (Name and Number sort every group, so a moved channel wouldn't stay put).
     */
    fun canReorder(groupId: String) = groupId != ChannelGroup.SEARCH && groupId != ChannelGroup.RECENT &&
        settings.value.channelSort == ChannelSort.PLAYLIST

    fun saveOrder(groupId: String, keys: List<String>) = viewModelScope.launch {
        when {
            groupId == ChannelGroup.FAVORITES -> prefs.setFavoritesOrder(keys)
            groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) -> prefs.setCustomGroupOrder(groupId, keys)
            else -> prefs.setChannelOrder(groupId, keys)
        }
    }

    /** Copy to a playlist group, or add to one of your own groups. */
    fun copyToGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch {
        if (groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)) prefs.addToCustomGroup(groupId, channel.key)
        else prefs.copyChannel(groupId, channel.key)
    }

    /** True if [channel] is only in [groupId] because it was copied there. */
    fun isCopyIn(groupId: String, channel: LiveChannel): Boolean =
        channel.groupId != groupId && channel.key in userState.value.channelCopies[groupId].orEmpty()

    fun removeCopy(groupId: String, channel: LiveChannel) = viewModelScope.launch {
        prefs.removeChannelCopy(groupId, channel.key)
    }

    /** Groups a channel can be copied to (yours and the playlist's), minus the one it's in. */
    fun copyTargets(channel: LiveChannel): List<ChannelGroup> =
        uiState.value.groups.filter { g ->
            !g.special && g.id != channel.groupId &&
                (g.id.startsWith(ChannelGroup.CUSTOM_PREFIX) ||
                    channel.key !in userState.value.channelCopies[g.id].orEmpty())
        }

    fun previousChannel(): LiveChannel? = channelByKey(userState.value.previousChannelKey)

    /** The channel to start in the preview when Live TV opens ("Resume last channel in preview"). */
    suspend fun resumeCandidate(): LiveChannel? {
        val s = prefs.currentSettings()
        if (!s.resumeLastInPreview || !s.showPreview) return null
        val key = prefs.userState.first().lastChannelKey ?: return null
        val channels = withTimeoutOrNull(15_000) {
            displayChannels.first { list -> list.any { it.key == key } }
        } ?: return null
        if (skipCrashed(key)) return null
        return channels.firstOrNull { it.key == key }
    }

    /**
     * The app closed while [key] was starting last time: don't start it by itself again (a
     * channel that freezes the app would otherwise close it every time Live TV opens).
     */
    private fun skipCrashed(key: String): Boolean {
        if (playback.crashedWhileStarting != key || session.crashNoticeShown) return false
        session.crashNoticeShown = true
        val found = displayChannels.value.firstOrNull { it.key == key }?.name
        val name = found ?: "the last channel"
        com.nuvio.tv.livetv.record.LiveTvNotice.show(LiveTvTexts.trf("Live TV closed while {0} was starting last time, so it wasn't started again. Pick it to try again.", found ?: "the last channel".tr()))
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Start-up: the app closed while $name was starting last time; not starting it by itself")
        return true
    }

    /** The last watched channel, once each time the app is opened, when "Start in Full Screen" is on. */
    suspend fun autoPlayCandidate(): LiveChannel? {
        val open = LiveTvAppOpens.count
        if (session.autoPlayedForOpen == open) return null
        session.autoPlayedForOpen = open
        if (!prefs.currentSettings().autoPlayLastChannel) return null
        val key = prefs.userState.first().lastChannelKey ?: return null
        val channels = withTimeoutOrNull(15_000) {
            repository.channels.first { it.isNotEmpty() }
        } ?: return null
        if (skipCrashed(key)) return null
        return channels.firstOrNull { it.key == key }
            ?.let { c -> displayChannels.value.firstOrNull { it.key == c.key } ?: c }
    }
}

/** The most channels one Channel Row list shows (a huge group would otherwise mean thousands of tiles). */
private const val ROW_LIST_MAX = 300

/** How far past the end of a show a catch-up replay keeps going (into the next shows). */
private const val CONTINUE_MS = 3L * 60 * 60 * 1000
/** The least a "just the show" catch-up link asks for (see startCatchup). */
private const val SHORT_LINK_MIN_MS = 30 * 60_000L

/** How long a replay waits for the server's time zone before playing without it. */
private const val ZONE_WAIT_MS = 5_000L

/** A replay asked for again shows up within this (the time zone looked up first included), or it wasn't. */
private const val REPLAY_ASK_WAIT_MS = 10_000L

/** The waiting screen gives way to the small "Loading…" after this long. */
private const val REPLAY_WAIT_MAX_MS = 60_000L

/** A skip inside the stream that shows its picture within this gets no waiting screen. */
private const val SEEK_GRACE_MS = 600L

/** A replay playing with no picture yet keeps the waiting screen this long at most (sound only, or video this TV can't show). */
private const val PLAYING_NO_PICTURE_MS = 3_000L
/** Playlists already told this run that their server's time zone is unknown (one notice each). */
private val zoneWarned: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

/** A TMDB 24/7 match as the show info the guide's panels already know how to show. */
private fun com.nuvio.tv.livetv.data.LiveTv247Matcher.Match.toMeta() = com.nuvio.tv.domain.model.MetaPreview(
    id = "tmdb247:" + kind + ":" + title,
    type = when (kind) {
        "series" -> com.nuvio.tv.domain.model.ContentType.SERIES
        "movie", "collection" -> com.nuvio.tv.domain.model.ContentType.MOVIE
        else -> com.nuvio.tv.domain.model.ContentType.UNKNOWN
    },
    name = title,
    poster = poster,
    posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
    background = backdrop,
    logo = null,
    description = overview,
    releaseInfo = year,
    imdbRating = rating,
    genres = emptyList()
)

/** How long catch-up sticks to TS on a provider whose HLS replays failed, before trying HLS again. */
private const val HLS_RETRY_MS = 7L * 24 * 3_600_000L

/** How long the offer of a lighter copy of a replay that freezes stays up (it comes back at the next freeze). */
private const val LIGHTER_OFFER_MS = 25_000L

/**
 * Of [candidates] (copies of a channel and the quality in each one's name), the best one below
 * [quality]: "HD" before "SD" for an "FHD" channel, the first of equals. Null when [quality] is
 * unknown or already the lowest, or none is below it ("FHD+" isn't lighter than "FHD").
 */
/**
 * The show a replay that began in [cur] is in once it has played past [cur]'s end, to [absolute]
 * (wall clock): the guide's show at that time. That can be the guide's own, longer listing of
 * [cur] (same start: the session's copy was read before the provider's listings came in), which
 * used to leave the title and seek bar on the old show for good. With no show in the guide
 * there, a stand-in under [cur]'s name (shows that overrun), as long as [cur] or up to the next
 * listed show: before, the bar stayed full on the old show and the replay stopped at the end
 * of what it had.
 */
internal fun showAfter(cur: EpgProgram, list: List<EpgProgram>, absolute: Long): EpgProgram {
    list.firstOrNull { absolute >= it.startMs && absolute < it.stopMs }?.let { return it }
    val from = list.filter { it.stopMs <= absolute }.maxOfOrNull { it.stopMs }?.coerceAtLeast(cur.stopMs) ?: cur.stopMs
    val len = (cur.stopMs - cur.startMs).coerceAtLeast(30 * 60_000L)
    val start = from + (absolute - from) / len * len
    val until = list.filter { it.startMs > absolute }.minOfOrNull { it.startMs } ?: Long.MAX_VALUE
    return EpgProgram(startMs = start, stopMs = minOf(start + len, until), title = cur.title, category = cur.category, icon = cur.icon)
}

/**
 * The show on at [absolute] for a replay of [cur] skipped outside it. After it: see [showAfter].
 * Before it: the guide's show then (one that runs on into [cur] ends where [cur] starts), or, in
 * a hole in the guide, one made of the hole, named [holeTitle]. Null before the guide's first show.
 */
internal fun showAt(cur: EpgProgram, list: List<EpgProgram>, absolute: Long, holeTitle: String): EpgProgram? {
    if (absolute >= cur.startMs && absolute < cur.stopMs) return cur
    if (absolute >= cur.stopMs) return showAfter(cur, list, absolute)
    list.firstOrNull { absolute >= it.startMs && absolute < it.stopMs }?.let {
        return if (it.stopMs > cur.startMs) it.copy(stopMs = cur.startMs) else it
    }
    val from = list.filter { it.stopMs <= absolute }.maxOfOrNull { it.stopMs } ?: return null
    val until = list.filter { it.startMs > absolute }.minOfOrNull { it.startMs }?.coerceAtMost(cur.startMs) ?: cur.startMs
    return EpgProgram(startMs = from, stopMs = until, title = holeTitle)
}

internal fun <T> pickLighter(quality: String?, candidates: List<Pair<T, String?>>): Pair<T, String>? {
    val rank = qualityRank(quality)
    if (rank < 2) return null
    var best: Pair<T, String>? = null
    for ((c, q) in candidates) {
        val r = qualityRank(q)
        if (q == null || r !in 1 until rank) continue
        if (best == null || r > qualityRank(best.second)) best = c to q
    }
    return best
}

/** "4K" 4, "FHD" 3, "HD" 2, "SD" 1, none 0 (see [backupQuality]). */
internal fun qualityRank(quality: String?): Int = when (quality) {
    "4K" -> 4
    "FHD" -> 3
    "HD" -> 2
    "SD" -> 1
    else -> 0
}

/**
 * A channel's name without what differs between copies of the same channel: a country or
 * provider prefix ("US: ", "UK | "), bracketed notes and quality or backup words ("HD", "4K",
 * "Backup", "FHD"…). "US: ESPN HD" and "ESPN (Backup)" both give "espn".
 */
// Made once (making a pattern is slow; this runs for every channel in the list).
private val BACKUP_PREFIX = Regex("""^\s*[a-z]{2,4}\s*[:|]\s*""")
private val BACKUP_PREFIX_DASH = Regex("""^\s*[a-z]{2,3}\s+-\s+""")
private val BACKUP_BRACKETS = Regex("""[\[(][^\])]*[\])]""")
// Sound layout written in the name ("5.1", "7.1", "2.0"): left in, it would read as part of the name.
private val BACKUP_AUDIO = Regex("""(?<![\d.])[257]\.[01](?![\d.])""")
private fun backupNoise(resolutions: String) =
    Regex("""\b(hd|fhd|uhd|sd|4k|8k|hevc|h\.?26[45]|$resolutions|\d{2}\s?fps|backup|bkp|bk|alt|alternate|raw|ᴴᴰ)\b""")
private val BACKUP_NOISE = backupNoise("1080[pi]?|720p?|2160p?")
/** The quality written in a channel's name ("4K", "FHD", "HD", "SD"), or null. */
internal fun backupQuality(name: String): String? {
    val n = name.lowercase()
    fun has(re: String) = Regex(re).containsMatchIn(n)
    return when {
        has("""\b(4k|uhd|2160p?)\b""") -> "4K"
        has("""\b(fhd|1080[pi]?)\b""") -> "FHD"
        has("""\b(hd|720p?)\b""") || n.contains("ᴴᴰ") -> "HD"
        has("""\bsd\b""") -> "SD"
        else -> null
    }
}

internal fun backupName(name: String): String = normalizedChannelName(name, BACKUP_NOISE)

private fun normalizedChannelName(name: String, noise: Regex): String {
    var s = name.lowercase()
    s = s.replace(BACKUP_PREFIX, "")
    s = s.replace(BACKUP_PREFIX_DASH, "")
    s = s.replace(BACKUP_BRACKETS, " ")
    s = s.replace(BACKUP_AUDIO, " ")
    s = s.replace(noise, " ")
    return s.filter { it.isLetterOrDigit() || it == ' ' }.split(' ').filter { it.isNotBlank() }.joinToString(" ")
}

private val STATION_NOTE = Regex("""[\[(]([^\])]*)[\])]""")

/** The call sign or region in brackets ("FOX (WNYW)" -> "wnyw"), not quality notes like "(HD)". */
internal fun stationNote(name: String): String? =
    STATION_NOTE.findAll(name.lowercase()).map { it.groupValues[1].trim() }
        .firstOrNull { it.isNotBlank() && backupName(it).isNotBlank() }

/** The parts of the saved user state that [buildUi] reads; keep in step with it. */
internal fun sameForLiveTvLists(a: LiveUserState, b: LiveUserState): Boolean =
    a.favorites == b.favorites && a.recent == b.recent &&
        a.hiddenChannels == b.hiddenChannels && a.hiddenGroups == b.hiddenGroups &&
        a.hiddenPlaylists == b.hiddenPlaylists &&
        a.lockedGroups == b.lockedGroups && a.customGroups == b.customGroups &&
        a.channelOrder == b.channelOrder && a.groupOrder == b.groupOrder &&
        a.channelCopies == b.channelCopies && a.favoriteGroups == b.favoriteGroups

/** The guide's groups and the channels of [groupIdRaw], from your saved choices (also used by Home's row). */
internal fun buildUi(
    channels: List<LiveChannel>,
    user: LiveUserState,
    s: LiveTvSettings,
    groupIdRaw: String?,
    query: String,
    hasSrc: Boolean,
    /**
     * Home row: the asked-for group or nothing. Favorites / Recently watched work even when
     * hidden from the guide's group list, and a group that's gone shows no channels instead
     * of falling back to All channels (thousands of cards on the home screen).
     */
    exactGroup: Boolean = false,
    stations: GuideStations? = null
): LiveTvUiState {
    val visibility = liveTvChannelVisibility(channels, user, s)
    val notHidden = visibility.notHidden
    val shown = visibility.shown
    val lockedIds = visibility.lockedIds
    val visible = visibility.visible
    val byKey = visible.associateBy { it.key }
    // What your own groups can show: also channels whose playlist group is hidden.
    val customPool = notHidden.filter { it.groupId !in lockedIds }.associateBy { it.key }
    val favorites = user.favorites.mapNotNull { byKey[it] }
    val recent = user.recent.mapNotNull { byKey[it] }

    fun sorted(list: List<LiveChannel>): List<LiveChannel> = sortLiveTvChannels(list, s.channelSort)
    // Needed for search/zapping in every result. All channels can share it; favorites/custom
    // lists keep their own stable tie ordering. PLAYLIST still returns visible directly.
    val sortedVisible = sorted(visible)

    /**
     * With Playlist order, your order from "Reorder channels" wins. A channel you haven't placed
     * (one that was hidden when you reordered, or a new one) goes right after the channel above
     * it in the normal order, not at the bottom of the group. Name (A–Z) and Channel number sort
     * every group, reordered ones included (the saved order comes back with Playlist order).
     */
    fun ordered(groupId: String, list: List<LiveChannel>): List<LiveChannel> {
        val order = user.channelOrder[groupId]?.takeIf { s.channelSort == ChannelSort.PLAYLIST }
            ?: return if (list === visible) sortedVisible else sorted(list)
        val byKeyHere = list.associateBy { it.key }
        val placed = order.mapNotNull { byKeyHere[it] }.distinctBy { it.key }
        val placedKeys = placed.mapTo(HashSet()) { it.key }
        if (placedKeys.size == list.size) return placed
        // Each unplaced channel waits behind the nearest placed channel above it.
        val behind = HashMap<String?, MutableList<LiveChannel>>()
        var above: String? = null
        for (c in if (list === visible) sortedVisible else sorted(list)) {
            if (c.key in placedKeys) above = c.key else behind.getOrPut(above) { ArrayList() } += c
        }
        val out = ArrayList<LiveChannel>(list.size)
        behind[null]?.let { out += it }
        for (p in placed) {
            out += p
            behind[p.key]?.let { out += it }
        }
        return out
    }

    /** A playlist group's own channels plus channels copied into it. */
    fun groupChannels(groupId: String): List<LiveChannel> {
        val own = visible.filter { it.groupId == groupId }
        val ownKeys = own.mapTo(HashSet()) { it.key }
        val copies = user.channelCopies[groupId].orEmpty().mapNotNull { byKey[it] }.filter { it.key !in ownKeys }
        return own + copies
    }

    fun countRows(list: List<LiveChannel>): Int =
        stations?.let { index -> list.distinctBy { index.station(it.key) }.size } ?: list.size
    val groups = mutableListOf<ChannelGroup>()
    // No "Search" entry at the top of the groups any more: it broke the list and the menu.
    // The remote's search key still opens search.
    if (s.showFavoritesGroup) groups += ChannelGroup(ChannelGroup.FAVORITES, "Favorites", countRows(favorites), special = true)
    if (s.showRecentGroup) groups += ChannelGroup(ChannelGroup.RECENT, "Recently watched", countRows(recent), special = true)
    if (s.showAllChannelsGroup) groups += ChannelGroup(ChannelGroup.ALL, "All channels", countRows(visible), special = true)

    // Your own groups first, then the playlist's groups, then the saved order on top.
    val regular = mutableListOf<ChannelGroup>()
    val custom = user.customGroups
        .filter { it.id !in user.hiddenGroups }
        .map { g -> ChannelGroup(g.id, g.name, if (stations == null) g.channelKeys.count { it in customPool } else countRows(g.channelKeys.mapNotNull(customPool::get)), locked = g.id in lockedIds) }
    regular += custom
    val playlistGroups = LinkedHashMap<String, Pair<String, Int>>()
    val groupStations = if (stations != null) HashMap<String, MutableSet<String>>() else null
    shown.forEach { c ->
        if (stations != null && !groupStations!!.getOrPut(c.groupId) { HashSet() }.add(stations.station(c.key))) return@forEach
        val cur = playlistGroups[c.groupId]
        playlistGroups[c.groupId] = (cur?.first ?: c.group) to ((cur?.second ?: 0) + 1)
    }
    val groupSource = HashMap<String, String>()
    shown.forEach { c -> groupSource.putIfAbsent(c.groupId, c.sourceId) }
    // Each playlist's groups in the provider's own order where it gave one (Xtream logins),
    // not the order their channels happen to come in. Groups it didn't name follow.
    val providerRanks = com.nuvio.tv.livetv.model.PlaylistGroupOrder.ranks
    val sourceIndex = HashMap<String, Int>().also { m -> shown.forEach { c -> m.putIfAbsent(c.sourceId, m.size) } }
    val playlistGroupList = if (providerRanks.isEmpty()) playlistGroups.entries.toList()
    else playlistGroups.entries.sortedWith(
        compareBy({ sourceIndex[groupSource[it.key]] ?: Int.MAX_VALUE }, { providerRanks[it.key] ?: Int.MAX_VALUE })
    )
    playlistGroupList.forEach { (id, v) ->
        val copied = user.channelCopies[id].orEmpty().count { k ->
            byKey[k]?.let { it.groupId != id && (stations == null || groupStations!!.getValue(id).add(stations.station(k))) } == true
        }
        regular += ChannelGroup(id, v.first, v.second + copied, sourceId = groupSource[id], locked = id in lockedIds)
    }
    val orderIndex = user.groupOrder.withIndex().associate { (i, id) -> id to i }
    // Playlists in their own order (your own groups first), for keeping each playlist's
    // groups together when sorting by name.
    val playlistIndex = HashMap<String, Int>().also { m -> shown.forEach { c -> m.putIfAbsent(c.sourceId, m.size) } }
    val orderedRegular = when (s.groupSort) {
        // As the playlist lists them (your own groups first).
        "playlist" -> regular
        // A–Z, kept per playlist when playlist headings are on.
        "name" -> regular.sortedWith(
            compareBy<ChannelGroup>(
                { g -> if (g.sourceId == null) -1 else if (s.groupPlaylistHeadings) playlistIndex[g.sourceId] ?: Int.MAX_VALUE else 0 },
                { g -> g.title.lowercase() }
            )
        )
        // Your order (Reorder groups). A group you haven't placed yet (e.g. one just added in
        // the playlist) goes right after the group above it in the playlist.
        else -> if (orderIndex.isEmpty()) regular else {
            val result = regular.filter { it.id in orderIndex }.sortedBy { orderIndex[it.id] }.toMutableList()
            regular.forEachIndexed { i, g ->
                if (g.id !in orderIndex) {
                    val above = if (i > 0) result.indexOfFirst { it.id == regular[i - 1].id } else -1
                    result.add(above + 1, g)
                }
            }
            result
        }
    }
    // Favorite groups (starred from the group menu) go first, in the order above.
    val pinned = if (user.favoriteGroups.isEmpty()) orderedRegular else {
        val (fav, rest) = orderedRegular.partition { it.id in user.favoriteGroups }
        fav.map { it.copy(favorite = true) } + rest
    }
    groups += pinned

    val defaultGroupId = when {
        s.showAllChannelsGroup -> ChannelGroup.ALL
        pinned.isNotEmpty() -> pinned.first().id
        s.showFavoritesGroup -> ChannelGroup.FAVORITES
        else -> ChannelGroup.ALL
    }
    val groupId = if (exactGroup) groupIdRaw ?: "" else groupIdRaw?.takeIf { id -> groups.any { it.id == id } } ?: defaultGroupId
    val rawList = when {
        groupId == ChannelGroup.ALL && s.showAllChannelsGroup -> ordered(ChannelGroup.ALL, visible)
        // "Playlist order" keeps your own order here; Number / Name sort these too.
        groupId == ChannelGroup.FAVORITES -> sorted(favorites)
        groupId == ChannelGroup.RECENT -> recent
        groupId == ChannelGroup.SEARCH -> {
            val q = query.trim()
            if (q.isEmpty()) emptyList() else sorted(visible.filter {
                it.name.contains(q, ignoreCase = true) || it.number.toString() == q
            })
        }
        groupId in lockedIds -> emptyList()
        groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) ->
            sorted(user.customGroups.firstOrNull { it.id == groupId }?.channelKeys?.mapNotNull { customPool[it] }.orEmpty())
        else -> ordered(groupId, groupChannels(groupId)).distinctBy { it.key }
    }
    val selectedRows = stations?.rows(rawList)
    val guideList = selectedRows?.channels ?: rawList
    val allRows = if (rawList === sortedVisible) selectedRows else stations?.rows(sortedVisible)
    // TiviMate's number override: 1, 2, 3… in the order the group shows them.
    val list = if (s.sequentialNumbers && groupId != ChannelGroup.SEARCH) {
        guideList.mapIndexed { i, c -> c.copy(number = i + 1) }
    } else guideList
    return LiveTvUiState(
        groups = groups,
        selectedGroupId = groupId,
        channels = list,
        stations = stations, selectedRows = selectedRows, allRows = allRows,
        ungroupedChannels = if (stations == null) list else rawList,
        allVisibleChannels = sortedVisible,
        hasSources = hasSrc,
        searchQuery = query,
        orderableGroupIds = pinned.map { it.id },
        customGroups = custom,
        defaultGroupId = defaultGroupId
    )
}

internal fun channelInGroup(channel: LiveChannel, groupId: String, user: LiveUserState): Boolean = when {
    groupId == ChannelGroup.ALL -> true
    groupId == ChannelGroup.FAVORITES -> channel.key in user.favorites
    groupId == ChannelGroup.RECENT -> channel.key in user.recent
    groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) ->
        user.customGroups.firstOrNull { it.id == groupId }?.channelKeys?.contains(channel.key) == true
    else -> channel.groupId == groupId || channel.key in user.channelCopies[groupId].orEmpty()
}
