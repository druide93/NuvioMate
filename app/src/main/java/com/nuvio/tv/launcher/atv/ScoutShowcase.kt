package com.nuvio.tv.launcher.atv

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.ScoutPick
import com.nuvio.tv.domain.model.ScoutPool

/** A title Scout shows off on the home screen, with why it offers it. */
internal class Chosen(val pick: ScoutPick, val reason: String?)

/**
 * Which Scout titles the home screen shows (the wallpaper, [ScoutWallpaperMaker], and the
 * launcher row, [ScoutLauncherRow]), and why Scout offers each, in the words of [res] (the app's
 * language).
 */
internal object ScoutShowcase {
    /**
     * Up to [max] titles with a backdrop, taken in turn from the picks, New for you, Trending
     * for you, each "Because you watched" row and the hidden gems, so it varies; each title once.
     */
    fun choose(pool: ScoutPool, res: Context, max: Int): List<Chosen> {
        val lanes = ArrayList<ArrayDeque<Chosen>>()
        fun lane(picks: List<ScoutPick>, label: (ScoutPick) -> String?) {
            val q = ArrayDeque(picks.filter { !it.backdrop.isNullOrBlank() }.map { Chosen(it, reasonFor(it, res) ?: label(it)) })
            if (q.isNotEmpty()) lanes += q
        }
        lane(pool.picked) { res.getString(R.string.scout_row_picked) }
        lane(pool.newForYou) { res.getString(R.string.scout_picks_row_new) }
        lane(pool.trendingForYou) { res.getString(R.string.scout_picks_row_trending) }
        pool.because.forEach { row -> lane(row.picks) { res.getString(R.string.scout_row_because_title, row.seedName) } }
        lane(pool.gems) { res.getString(R.string.scout_row_gems) }
        val out = ArrayList<Chosen>()
        val seen = HashSet<String>()
        while (out.size < max && lanes.any { it.isNotEmpty() }) {
            for (q in lanes) {
                while (q.isNotEmpty()) {
                    val c = q.removeFirst()
                    if (seen.add(c.pick.key)) {
                        out += c
                        break
                    }
                }
                if (out.size >= max) break
            }
        }
        return out
    }

    /** Why Scout offers [pick], as its rows say it. */
    fun reasonFor(pick: ScoutPick, res: Context): String? {
        val english = res.resources.configuration.locales[0]?.language == "en"
        val word = pick.whyKeyword?.takeIf { english }
        val person = pick.whyPerson
        return when {
            !pick.aiReason.isNullOrBlank() -> pick.aiReason
            pick.stretch -> res.getString(R.string.scout_picks_why_stretch)
            person != null && word != null && pick.whyLoved -> res.getString(R.string.scout_picks_why_person_keyword, person, word)
            person != null && pick.whyLoved -> res.getString(R.string.scout_picks_why_person_loved, person)
            person != null -> res.getString(R.string.scout_picks_why_person, person)
            word != null -> res.getString(R.string.scout_picks_why_keyword, word)
            !pick.seedName.isNullOrBlank() -> res.getString(R.string.scout_row_because_title, pick.seedName)
            else -> null
        }
    }

    /** The title's page in this app (the app named, so another Nuvio app never answers it). */
    fun link(pick: ScoutPick): String =
        "nuvio://detail/${if (pick.tv) "series" else "movie"}/tmdb:${pick.tmdbId}"
}
