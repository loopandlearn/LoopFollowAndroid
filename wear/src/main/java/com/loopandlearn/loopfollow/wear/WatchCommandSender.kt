package com.loopandlearn.loopfollow.wear

import android.content.Context
import com.loopandlearn.loopfollow.watch.WatchCommand
import com.loopandlearn.loopfollow.watch.WatchCommandReply
import com.loopandlearn.loopfollow.watch.WatchPaths
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * Sends a command through the phone when it is reachable, otherwise directly. Falls back to sending directly only
 * when the command never left the watch; a command that may have reached the phone is never sent a second time.
 */
object WatchCommandSender {
    private const val LAST_INSULIN_KEY = "lastInsulinSentAt"

    private fun prefs(context: Context) = context.getSharedPreferences("watch", Context.MODE_PRIVATE)

    /** When insulin was last sent from the watch, through the phone or directly. Set before sending, since a command without a clear reply may still have gone through. */
    fun lastInsulinSentAt(context: Context): Double? = prefs(context).getString(LAST_INSULIN_KEY, null)?.toDoubleOrNull()

    /** Commands go through the phone, or directly when the phone sent what that needs. */
    fun canSendCommands(reachable: Boolean): Boolean = reachable || WatchCredentialsStore.current?.remote != null

    /**
     * One command at a time. The send and its bookkeeping (insulin time, one-time code, follow-up fetches) run to the
     * end even when the screen that started it is closed.
     */
    suspend fun send(context: Context, action: WatchCommand.Action): WatchCommandReply {
        if (!sending.tryLock()) return WatchCommandReply(false, "Another command is being sent. Check Loop or Trio before trying again.")
        return try {
            withContext(NonCancellable) { sendNow(context, action) }
        } finally {
            sending.unlock()
        }
    }

    private val sending = Mutex()

    private suspend fun sendNow(context: Context, action: WatchCommand.Action): WatchCommandReply {
        if (action.deliversInsulin) {
            prefs(context).edit().putString(LAST_INSULIN_KEY, nowSeconds().toString()).commit()
        }
        if (WatchSession.isReachable.value) {
            when (val result = WatchSession.requestWithResult(WatchPaths.COMMAND, WatchCommand(action = action).encoded(), PHONE_REPLY_TIMEOUT_MILLIS)) {
                is WatchSession.RequestResult.Replied ->
                    return WatchCommandReply.decode(result.data) ?: WatchCommandReply(false, "Unexpected reply from the phone.")
                WatchSession.RequestResult.NoReply ->
                    return WatchCommandReply(false, "No reply from the phone. The command may still have been sent: check Loop or Trio before trying again.")
                WatchSession.RequestResult.NotDelivered -> Unit
            }
        }
        if (action == WatchCommand.Action.SnoozeAlarm || action is WatchCommand.Action.SnoozeAll) {
            return WatchCommandReply(false, "Snoozing needs the phone, which is not reachable right now.")
        }
        val credentials = WatchCredentialsStore.current
        val config = WatchSession.state.value?.remote
        if (credentials == null || config == null) {
            return WatchCommandReply(false, "Phone not reachable. Open LoopFollow on the phone and keep it near the watch.")
        }
        val reply = DirectCommandSender.send(context, action, credentials, config)
        if (reply.success) WatchSession.followUpDirectCommand(action, credentials, config)
        return reply
    }

    /** Longest wait for the phone's verdict before telling the user it is unknown. */
    private const val PHONE_REPLY_TIMEOUT_MILLIS = 30_000L
}
