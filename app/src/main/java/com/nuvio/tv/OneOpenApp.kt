package com.nuvio.tv

import android.app.Activity
import android.content.Intent
import android.util.Log
import java.lang.ref.WeakReference

/**
 * Live TV fork: the app is open once, never stacked on itself.
 *
 * The app has several doors, each its own activity class: the launcher icon (one per icon
 * colour, see IptvIconActivities), and MainActivity for links and the launcher rows ("Continue
 * watching", Scout, Live TV rows). Android only reuses an open copy for the same class, so using
 * another door stacked a second full copy of the app on the first (Continue watching on top of
 * Live TV, then ATV Launcher's icon on top of both, which it opens without the launcher's own
 * MAIN intent). Back then walked from one copy to the next instead of leaving, and the copies
 * shared Live TV's single player: its picture froze on one copy (every frame dropped) while the
 * stream ran on. A new copy now hands what it was opened for to the copy already open (which
 * takes links and launches in onNewIntent) and closes before showing anything.
 */
internal object OneOpenApp {
    private const val TAG = "OneOpenApp"

    /** Set on a handed-over intent: the copy it reaches never hands it on again (no loop). */
    private const val EXTRA_HANDED_OVER = "com.nuvio.tv.ONE_OPEN_APP_HANDED_OVER"

    private val open = ArrayList<WeakReference<Activity>>()

    /**
     * Call from onCreate, after super.onCreate. True when [activity] gave its intent to the
     * copy already open and is closing: onCreate must stop there.
     */
    fun handOverIfAlreadyOpen(activity: Activity, restoring: Boolean): Boolean {
        open.removeAll { it.get().let { a -> a == null || a.isDestroyed } }
        val intent = activity.intent
        val existing = open.firstNotNullOfOrNull { ref -> ref.get()?.takeIf { !it.isFinishing } }
        // Rebuilt after a rotation or process death: Android is restoring its own back stack.
        // A launch that clears the task (restart after a crash) closes the old copy anyway.
        if (existing == null || restoring || intent == null ||
            intent.getBooleanExtra(EXTRA_HANDED_OVER, false) ||
            intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0
        ) {
            open += WeakReference(activity)
            return false
        }
        val forward = Intent(intent)
            .setClass(activity, existing.javaClass)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_HANDED_OVER, true)
        Log.i(TAG, "${activity.javaClass.simpleName} opened while ${existing.javaClass.simpleName} is open " +
            "(action=${intent.action}, link=${intent.dataString != null}, launch=${intent.getStringExtra("launchMode")}): handed over")
        val close = { if (activity.isTaskRoot) activity.finishAndRemoveTask() else activity.finish() }
        // Same door as the open copy: closed first, so CLEAR_TOP brings back the open copy and
        // not this one (a closing copy is skipped). Another door: opened first, so a failed
        // hand-over leaves this copy on screen rather than nothing.
        val sameDoor = existing.javaClass == activity.javaClass
        if (sameDoor) close()
        val sent = runCatching { activity.startActivity(forward) }
            .onFailure { Log.w(TAG, "hand-over failed", it) }
            .isSuccess
        if (!sent && !sameDoor) {
            open += WeakReference(activity)
            return false
        }
        if (!sameDoor) close()
        @Suppress("DEPRECATION")
        runCatching { activity.overridePendingTransition(0, 0) }
        return true
    }

    /** Call from onDestroy. */
    fun closed(activity: Activity) {
        open.removeAll { it.get().let { a -> a == null || a === activity } }
    }
}
