package dev.t1m3.qplayer.android.kmp

import dev.t1m3.qplayer.app.ControllerBridge
import java.util.ArrayList
import java.util.concurrent.Executor

/**
 * Host work for the bridge owner thread, usable before the bridge exists.
 *
 * Android services (the media session, the overlay, the library scan, the font index)
 * live outside the bridge, but controller and settings state may only change on the
 * owner thread. Settings hooks can post work while the bridge is still being built (the
 * settings load fires them), so tasks queue here until [attach] hands them to
 * [ControllerBridge.hostExecutor].
 */
class OwnerTasks : Executor {
    private val pending = ArrayList<Runnable>()
    private var target: Executor? = null

    fun attach(bridge: ControllerBridge) {
        val queued = synchronized(this) {
            target = bridge.hostExecutor
            ArrayList(pending).also { pending.clear() }
        }
        queued.forEach(bridge.hostExecutor::execute)
    }

    /** Queues [task] for the owner thread; callable from any thread. */
    override fun execute(task: Runnable) {
        val executor = synchronized(this) { target ?: run { pending.add(task); null } }
        executor?.execute(task)
    }
}
