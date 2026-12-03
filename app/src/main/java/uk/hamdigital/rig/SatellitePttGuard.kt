package uk.hamdigital.rig

/**
 * Optional pre/post PTT hooks installed by the advanced satellite page.
 * This covers both the on-screen PTT and hardware/external PTT because both
 * ultimately pass through IcomNet.ptt().
 */
object SatellitePttGuard {
    private val lock = Any()
    @Volatile private var prepareAction: (() -> Boolean)? = null
    @Volatile private var restoreAction: (() -> Unit)? = null

    fun install(prepare: () -> Boolean, restore: () -> Unit) {
        synchronized(lock) {
            prepareAction = prepare
            restoreAction = restore
        }
    }

    fun clear() {
        synchronized(lock) {
            prepareAction = null
            restoreAction = null
        }
    }

    /** Must tune to the satellite uplink before the transmitter is keyed. */
    fun prepareForTx(): Boolean {
        val action = prepareAction ?: return true
        return runCatching(action).getOrDefault(false)
    }

    /** Return to downlink after the transmitter is actually unkeyed. */
    fun restoreReceive() {
        val action = restoreAction ?: return
        runCatching(action)
    }
}
