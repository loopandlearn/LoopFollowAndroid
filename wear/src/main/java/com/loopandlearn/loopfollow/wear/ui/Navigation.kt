package com.loopandlearn.loopfollow.wear.ui

import androidx.navigation.NavHostController
import com.loopandlearn.loopfollow.watch.WatchCommand

/** A bolus amount taken from the AID's recommendation, so it can be checked again before sending. */
data class BolusRecommendation(val units: Double, val at: Double)

/** What a confirmation screen sends, and how it describes it. */
data class CommandRequest(
    val title: String,
    val lines: List<String>,
    val action: WatchCommand.Action,
    val deliversInsulin: Boolean,
    val recommendation: BolusRecommendation? = null,
)

/** Owns the navigation so a finished command can return to the glucose page. */
class WatchNavigator(private val nav: NavHostController) {
    val pendingRequest: CommandRequest? get() = pending

    fun push(route: String) = nav.navigate(route)

    fun confirm(request: CommandRequest) {
        pending = request
        nav.navigate(WatchRoute.CONFIRM)
    }

    fun popToRoot() {
        nav.popBackStack(WatchRoute.HOME, inclusive = false)
    }

    fun pop() {
        nav.popBackStack()
    }

    private companion object {
        var pending: CommandRequest? = null
    }
}
