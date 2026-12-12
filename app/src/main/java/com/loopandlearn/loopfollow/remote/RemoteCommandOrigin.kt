package com.loopandlearn.loopfollow.remote

import com.loopandlearn.loopfollow.engine.TreatmentsSite
import com.loopandlearn.loopfollow.storage.Observable
import java.util.Collections
import java.util.WeakHashMap

/** Where a bolus or carb command was entered. */
sealed interface RemoteCommandOrigin {
    /**
     * Entered on a command screen of the phone; [screenOpenedWith] is the treatments marker when that screen opened,
     * read from [site].
     */
    data class Phone(val screenOpenedWith: String?, val site: TreatmentsSite) : RemoteCommandOrigin

    /** Relayed from the watch, which may show older data than the phone. */
    data object Watch : RemoteCommandOrigin

    /**
     * The treatments marker the command carries: the older of the marker when the screen opened and [current], or
     * whichever of them exists. The marker from when the screen opened counts only while its site is [currentSite].
     * Watch commands carry none.
     */
    fun knownThroughID(
        current: String? = Observable.treatmentsKnownThroughID.value,
        currentSite: TreatmentsSite = TreatmentsSite.current(),
    ): String? = when (this) {
        is Phone -> listOfNotNull(screenOpenedWith.takeIf { site == currentSite }, current).minOrNull()
        Watch -> null
    }

    /** A phone origin that has no marker of [site] takes [marker] from [site]; every other origin is unchanged. */
    fun adoptingFirstMarker(marker: String?, site: TreatmentsSite): RemoteCommandOrigin {
        if (marker == null || this !is Phone || (screenOpenedWith != null && this.site == site)) return this
        return Phone(marker, site)
    }

    companion object {
        /** A phone command screen that is opening now, with the current treatments marker. */
        fun phoneScreenAppeared(
            marker: String? = Observable.treatmentsKnownThroughID.value,
            site: TreatmentsSite = TreatmentsSite.current(),
        ): RemoteCommandOrigin = Phone(marker, site)
    }
}

/**
 * The origin of a phone command screen, kept from the moment the screen opened until it closes, through tab and app
 * switches. A screen that opened without a marker of the current site takes the first marker that arrives and keeps
 * that one. It belongs to the screen's navigation entry and is followed for as long as that entry exists.
 */
class RemoteCommandScreenOrigin(initial: RemoteCommandOrigin = RemoteCommandOrigin.phoneScreenAppeared()) {
    @Volatile
    var origin: RemoteCommandOrigin = initial
        private set

    init {
        synchronized(open) { open.add(this) }
    }

    companion object {
        private val open: MutableSet<RemoteCommandScreenOrigin> = Collections.newSetFromMap(WeakHashMap())

        /** Hands a treatments marker read from [site] to every open command screen. */
        fun markerArrived(marker: String?, site: TreatmentsSite) {
            val screens = synchronized(open) { open.toList() }
            for (screen in screens) screen.origin = screen.origin.adoptingFirstMarker(marker, site)
        }
    }
}
