package com.nuvio.tv.launcher.atv

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.Log
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import com.nuvio.tv.core.scout.ScoutEngine
import com.nuvio.tv.domain.model.ScoutFeature
import com.nuvio.tv.domain.model.ScoutPool
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * A "Scout" row on the launcher's home screen (a preview channel, like Live TV's rows): the titles
 * the Scout wallpaper shows ([ScoutShowcase]), each card the title's backdrop (16:9), its name,
 * year, rating and why Scout offers it. Made for ATV Launcher's "Hero Row" style (full-width
 * banners) in a Recommended section that shows this row; any launcher that shows app rows can
 * show it. OK on a card opens the title's page in this app.
 *
 * Made at app start and again when the Scout picks change (TCL TVs don't let the app start by
 * itself, so not while it's closed). Cards are updated in place, so the row doesn't jump.
 */
@Singleton
class ScoutLauncherRow @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: dagger.Lazy<ScoutEngine>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    fun start() {
        if (!ScoutFeature.available) return
        scope.launch {
            delay(START_DELAY_MS)
            Log.i(TAG, "following the Scout picks")
            engine.get().pool.filterNotNull().collectLatest { pool ->
                delay(SETTLE_MS)
                runCatching { publish(pool) }.onFailure { Log.w(TAG, "not published", it) }
            }
        }
    }

    private suspend fun publish(pool: ScoutPool) = lock.withLock {
        val hasTvProvider = runCatching { context.packageManager.resolveContentProvider("android.media.tv", 0) != null }.getOrDefault(false)
        if (!hasTvProvider) { Log.i(TAG, "no home-screen channels on this device"); return@withLock }
        val res = AtvWall.inAppLanguage(context)
        val chosen = ScoutShowcase.choose(pool, res, MAX_CARDS)
        if (chosen.isEmpty()) { Log.i(TAG, "no Scout title with a backdrop yet"); return@withLock }
        val store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val helper = PreviewChannelHelper(context)

        // Found by its name (a saved number alone isn't trusted, see LiveTvLauncherRows); extra copies go.
        val named = channelIdsNamed(ROW_NAME).sorted()
        var channelId = store.getLong(KEY_CHANNEL, -1L).takeIf { it in named } ?: named.firstOrNull() ?: -1L
        named.filter { it != channelId }.forEach { runCatching { helper.deletePreviewChannel(it) } }
        if (channelId < 0) {
            val open = context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
                ?: context.packageManager.getLaunchIntentForPackage(context.packageName)
            val channel = PreviewChannel.Builder()
                .setDisplayName(ROW_NAME)
                .setAppLinkIntentUri(Uri.parse((open ?: Intent()).toUri(Intent.URI_INTENT_SCHEME)))
                .setLogo(appLogo())
                .build()
            channelId = runCatching { helper.publishChannel(channel) }.onFailure { Log.w(TAG, "row not made", it) }.getOrDefault(-1L)
            if (channelId < 0) return@withLock
            runCatching { TvContractCompat.requestChannelBrowsable(context, channelId) }
            Log.i(TAG, "made the Scout row (id $channelId)")
        }
        store.edit().putLong(KEY_CHANNEL, channelId).apply()

        val built = chosen.mapIndexed { index, c ->
            val pick = c.pick
            val art = sized(pick.backdrop!!)
            val open = Intent(Intent.ACTION_VIEW, Uri.parse(ScoutShowcase.link(pick)))
                .setPackage(context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val b = PreviewProgram.Builder()
                .setChannelId(channelId)
                .setType(if (pick.tv) TvContractCompat.PreviewPrograms.TYPE_TV_SERIES else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
                .setTitle(pick.name)
                .setPosterArtUri(Uri.parse(art))
                .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                .setIntentUri(Uri.parse(open.toUri(Intent.URI_INTENT_SCHEME)))
                .setInternalProviderId(pick.key)
                .setWeight(chosen.size - index)
            listOfNotNull(c.reason, pick.overview?.takeIf { it.isNotBlank() }).joinToString(" · ").takeIf { it.isNotEmpty() }
                ?.let { b.setDescription(it) }
            pick.released?.take(4)?.takeIf { it.length == 4 }?.let { b.setReleaseDate(it) }
            pick.rating?.takeIf { it > 0f }?.let {
                b.setReviewRatingStyle(TvContractCompat.PreviewPrograms.REVIEW_RATING_STYLE_PERCENTAGE)
                b.setReviewRating((it * 10).roundToInt().toString())
            }
            pick.key to b.build()
        }
        // Nothing changed since last time: the row stays exactly as it is.
        val signature = built.joinToString("|") { (key, p) -> key + "=" + p.title + "/" + p.posterArtUri + "/" + p.description } + "@" + channelId
        if (store.getString(KEY_SIGNATURE, null) == signature) { Log.i(TAG, "Scout row unchanged (${built.size} cards)"); return@withLock }

        val existing = HashMap<String, Long>()
        runCatching {
            context.contentResolver.query(
                TvContractCompat.buildPreviewProgramsUriForChannel(channelId),
                arrayOf(TvContractCompat.PreviewPrograms._ID, TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID),
                null, null, null
            )?.use { c -> while (c.moveToNext()) c.getString(1)?.let { existing[it] = c.getLong(0) } }
        }
        val keep = HashSet<Long>()
        var added = 0
        var updated = 0
        for ((key, program) in built) {
            runCatching {
                val old = existing[key]
                // Read with the cursor closed (PreviewChannelHelper.updatePreviewProgram leaves its read open).
                val current = old?.let { id ->
                    context.contentResolver.query(TvContractCompat.buildPreviewProgramUri(id), null, null, null, null)
                        ?.use { c -> if (c.moveToFirst()) PreviewProgram.fromCursor(c) else null }
                }
                if (old != null && current != null) {
                    if (current.hasAnyUpdatedValues(program)) {
                        context.contentResolver.update(TvContractCompat.buildPreviewProgramUri(old), program.toContentValues(), null, null)
                        updated++
                    }
                    keep += old
                } else {
                    keep += helper.publishPreviewProgram(program)
                    added++
                }
            }.onFailure { Log.w(TAG, "card $key", it) }
        }
        existing.values.filter { it !in keep }.forEach { runCatching { helper.deletePreviewProgram(it) } }
        store.edit().putString(KEY_SIGNATURE, signature).apply()
        Log.i(TAG, "Scout row: ${built.size} cards ($added new, $updated updated)")
    }

    /** Ids of this app's launcher channels with this name. */
    private fun channelIdsNamed(name: String): List<Long> = runCatching {
        val out = ArrayList<Long>()
        context.contentResolver.query(
            TvContractCompat.Channels.CONTENT_URI,
            arrayOf(TvContractCompat.Channels._ID, TvContractCompat.Channels.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { c -> while (c.moveToNext()) if (c.getString(1) == name) out += c.getLong(0) }
        out
    }.getOrDefault(emptyList())

    /** TMDB's 1280-wide copy of a backdrop: enough for a full-width banner, lighter than the original. */
    private fun sized(url: String): String =
        if (url.contains("image.tmdb.org/t/p/")) url.replace(Regex("/t/p/[^/]+/"), "/t/p/w1280/") else url

    private fun appLogo(): Bitmap {
        val d = context.packageManager.getApplicationIcon(context.packageName)
        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 160, 160)
        d.draw(Canvas(bmp))
        return bmp
    }

    private companion object {
        const val TAG = "ScoutRow"
        const val ROW_NAME = "Scout"
        const val PREFS = "scout_launcher_row"
        const val KEY_CHANNEL = "channel"
        const val KEY_SIGNATURE = "signature"
        const val MAX_CARDS = 20
        const val START_DELAY_MS = 50_000L
        const val SETTLE_MS = 15_000L
    }
}
