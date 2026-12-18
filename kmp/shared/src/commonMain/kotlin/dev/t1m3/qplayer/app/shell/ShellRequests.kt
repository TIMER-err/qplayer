package dev.t1m3.qplayer.app.shell

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Requests a host makes of the shell from outside the composition, such as a launcher
 * widget asking the activity it starts to show the play queue. A request stays pending
 * until the shell consumes it, so one made before the first composition (a cold start
 * from the widget) is not lost.
 */
object ShellRequests {
    private val queue = MutableStateFlow(false)

    val openQueuePending: StateFlow<Boolean> = queue.asStateFlow()

    fun requestOpenQueue() {
        queue.value = true
    }

    /** True once per request. */
    fun consumeOpenQueue(): Boolean {
        if (!queue.value) return false
        queue.value = false
        return true
    }
}
