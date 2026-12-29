package com.loopandlearn.loopfollow.ui.remote

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.ui.graphics.vector.ImageVector
import com.loopandlearn.loopfollow.remote.profiles.ProfileRemote
import com.loopandlearn.loopfollow.storage.RemoteType
import com.loopandlearn.loopfollow.storage.Storage
import com.loopandlearn.loopfollow.ui.Route

/** A command screen on the Remote tab. The tab's buttons and the Menu search both come from [remoteCommandEntries]. */
enum class RemoteCommandScreen(val title: String, extraKeywords: List<String>) {
    MEAL("Meal", listOf("carbs", "food")),
    BOLUS("Bolus", listOf("insulin")),
    TEMP_TARGET("Temp Target", listOf("target")),
    OVERRIDES("Overrides", listOf("override")),
    PROFILES("Profiles", listOf("profile", "therapy", "basal", "carb ratio", "sensitivity")),
    ;

    /** Extra words the Menu search matches besides the title. */
    val keywords: List<String> = extraKeywords + "remote"

    val icon: ImageVector
        get() = when (this) {
            MEAL -> Icons.Outlined.Restaurant
            BOLUS -> Icons.Outlined.Vaccines
            TEMP_TARGET -> Icons.Outlined.TrackChanges
            OVERRIDES -> Icons.Outlined.Tune
            PROFILES -> Icons.Outlined.Sync
        }
}

/** What the Remote tab offers for a remote setup. */
data class RemoteCommandState(
    val remoteType: RemoteType,
    val device: String,
    val loopApnsConfigured: Boolean,
    val trioAcceptsProfiles: Boolean,
    val loopAcceptsProfiles: Boolean,
) {
    companion object {
        fun current(): RemoteCommandState = RemoteCommandState(
            remoteType = Storage.remoteType.value,
            device = Storage.device.value,
            loopApnsConfigured = Storage.remoteKeyId.value.isNotEmpty() && Storage.remoteApnsKey.value.isNotEmpty() &&
                !Storage.teamId.value.isNullOrEmpty() && Storage.loopAPNSQrCodeURL.value.isNotEmpty() &&
                Storage.deviceToken.value.isNotEmpty() && Storage.bundleId.value.isNotEmpty(),
            trioAcceptsProfiles = ProfileRemote.TRIO.supportsAny(Storage.remoteCommands.value),
            loopAcceptsProfiles = ProfileRemote.LOOP.supportsAny(
                ProfileRemote.LOOP.acceptedCommands(Storage.remoteCommands.value, Storage.loopRemoteCommands.value),
            ),
        )
    }
}

/** A button on the Remote tab. An unavailable one is drawn greyed out with an explanation and is left out of search. */
data class RemoteCommandEntry(val screen: RemoteCommandScreen, val remoteType: RemoteType, val isAvailable: Boolean = true) {
    /** A new route for each tap, so a command screen's origin is taken when it opens. */
    fun route(): Route = when (remoteType) {
        RemoteType.TRC -> when (screen) {
            RemoteCommandScreen.MEAL -> Route.TrioMeal()
            RemoteCommandScreen.BOLUS -> Route.TrioBolus()
            RemoteCommandScreen.TEMP_TARGET -> Route.TrioTempTarget
            RemoteCommandScreen.OVERRIDES -> Route.TrioOverride
            RemoteCommandScreen.PROFILES -> Route.TherapyProfiles(ProfileRemote.TRIO)
        }
        else -> when (screen) {
            RemoteCommandScreen.MEAL -> Route.LoopCarbs()
            RemoteCommandScreen.BOLUS -> Route.LoopBolus()
            RemoteCommandScreen.OVERRIDES -> Route.LoopOverrides
            RemoteCommandScreen.PROFILES -> Route.TherapyProfiles(ProfileRemote.LOOP)
            RemoteCommandScreen.TEMP_TARGET -> error("Loop has no remote temp target")
        }
    }
}

/** The Remote tab's command buttons, in display order. Empty when the tab shows a message instead. */
fun remoteCommandEntries(state: RemoteCommandState): List<RemoteCommandEntry> = when (state.remoteType) {
    RemoteType.TRC -> if (state.device != "Trio") emptyList() else buildList {
        for (screen in listOf(RemoteCommandScreen.MEAL, RemoteCommandScreen.BOLUS, RemoteCommandScreen.TEMP_TARGET, RemoteCommandScreen.OVERRIDES)) {
            add(RemoteCommandEntry(screen, RemoteType.TRC))
        }
        if (state.trioAcceptsProfiles) add(RemoteCommandEntry(RemoteCommandScreen.PROFILES, RemoteType.TRC))
    }
    RemoteType.LOOP_APNS -> if (!state.loopApnsConfigured) emptyList() else buildList {
        for (screen in listOf(RemoteCommandScreen.MEAL, RemoteCommandScreen.BOLUS, RemoteCommandScreen.OVERRIDES)) {
            add(RemoteCommandEntry(screen, RemoteType.LOOP_APNS))
        }
        add(RemoteCommandEntry(RemoteCommandScreen.PROFILES, RemoteType.LOOP_APNS, isAvailable = state.loopAcceptsProfiles))
    }
    RemoteType.NONE -> emptyList()
}
