package uk.hamdigital.hytera

import org.junit.Assert.assertEquals
import org.junit.Test

class P60SessionPlaybackTest {
    private val events = mutableListOf<String>()
    private var canOpen = true
    private val playback = P60SessionPlayback(
        attach = { events += "open"; canOpen },
        detach = { events += "close" },
    )

    private fun update(
        connected: Boolean = true,
        background: Boolean = true,
        enabled: Boolean = true,
        occupied: Boolean = false,
        retained: Boolean = !occupied,
    ) = playback.update(connected, background, enabled, occupied, retained)

    @Test fun noSessionNoBackgroundOrDisabledMeansNoPlayback() {
        update(connected = false)
        update(background = false)
        update(enabled = false)
        update(occupied = true)
        assertEquals(emptyList<String>(), events)
    }

    @Test fun noSecondReceiverWhileThePageOwnsNetworkAudio() {
        update(occupied = true)
        update(occupied = true)
        playback.release()
        assertEquals(emptyList<String>(), events)
    }

    @Test fun pageDisposedAfterScreenOffHandsNetworkAudioToService() {
        update(occupied = true)
        update(retained = false)
        update()
        assertEquals(listOf("open"), events)
    }

    @Test fun clearedServiceOwnerIsReplacedButAnActivePageIsNeverReplaced() {
        update()
        update(retained = false)
        update(occupied = true)
        update(occupied = true)
        assertEquals(listOf("open", "close", "open", "close"), events)
    }

    @Test fun stickyRestartAttachesOnlyAfterLoginAndOncePerLink() {
        update(connected = false)
        update()
        update()
        update(connected = false)
        update()
        playback.release()
        playback.release()
        assertEquals(listOf("open", "close", "open", "close"), events)
    }

    @Test fun handoffAndDisablingPlaybackReleaseOnlyTheServiceOwner() {
        update()
        update(occupied = true)
        update(background = false)
        update()
        update(enabled = false)
        update(enabled = false)
        assertEquals(listOf("open", "close", "open", "close"), events)
    }

    @Test fun failedAttachDoesNotClaimAudioOrBlockNextAttempt() {
        canOpen = false
        update()
        playback.release()
        canOpen = true
        update()
        update(background = false)
        assertEquals(listOf("open", "open", "close"), events)
    }
}
