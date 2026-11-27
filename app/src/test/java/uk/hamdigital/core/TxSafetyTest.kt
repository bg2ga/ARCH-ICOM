package uk.hamdigital.core

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TxSafetyTest {
    @Test fun onlyNormalAudioModeAllowsTransmit() {
        assertFalse(TxSafety.blocksMode(AudioManager.MODE_NORMAL))
        assertTrue(TxSafety.blocksMode(AudioManager.MODE_IN_CALL))
        assertTrue(TxSafety.blocksMode(AudioManager.MODE_IN_COMMUNICATION))
        assertTrue(TxSafety.blocksMode(AudioManager.MODE_RINGTONE))
    }
}
