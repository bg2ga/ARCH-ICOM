package uk.hamdigital.rig

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkKeepAliveTest {
    @Test fun onlyBackgroundTransientSendFailuresAreTolerated() {
        assertTrue(transientBackgroundNetworkError(true, "sendto failed: EPERM (Operation not permitted)"))
        assertTrue(transientBackgroundNetworkError(true, "Network is unreachable"))
        assertTrue(transientBackgroundNetworkError(true, "No route to host"))
        assertFalse(transientBackgroundNetworkError(false, "sendto failed: EPERM (Operation not permitted)"))
        assertFalse(transientBackgroundNetworkError(true, "认证未通过：用户名或密码错误"))
        assertFalse(transientBackgroundNetworkError(true, ""))
    }

    @Test fun backgroundWatchdogSuppressionIsBounded() {
        assertTrue(suppressBackgroundWatchdog(true, true, true, 10_000, 20_000))
        assertFalse(suppressBackgroundWatchdog(true, true, true, 10_000, 40_001))
        assertFalse(suppressBackgroundWatchdog(false, true, true, 10_000, 20_000))
        assertFalse(suppressBackgroundWatchdog(true, false, true, 10_000, 20_000))
        assertFalse(suppressBackgroundWatchdog(true, true, false, 10_000, 20_000))
        assertFalse(suppressBackgroundWatchdog(true, true, true, 0, 20_000))
    }
}
