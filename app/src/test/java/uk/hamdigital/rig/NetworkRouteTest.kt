package uk.hamdigital.rig

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkRouteTest {
    @Test fun vpnUsesDefaultNetwork() {
        assertEquals(NetworkRoutePreference.DEFAULT, chooseNetworkRoute(onVpn = true, hasWifi = true, hasDefault = true, tryAlternate = false))
    }

    @Test fun localRadioPrefersWifiThenFallsBackToDefault() {
        assertEquals(NetworkRoutePreference.WIFI, chooseNetworkRoute(onVpn = false, hasWifi = true, hasDefault = true, tryAlternate = false))
        assertEquals(NetworkRoutePreference.DEFAULT, chooseNetworkRoute(onVpn = false, hasWifi = true, hasDefault = true, tryAlternate = true))
    }

    @Test fun publicRadioAlsoPrefersWifiThenFallsBack() {
        assertEquals(NetworkRoutePreference.WIFI, chooseNetworkRoute(onVpn = false, hasWifi = true, hasDefault = true, tryAlternate = false))
        assertEquals(NetworkRoutePreference.DEFAULT, chooseNetworkRoute(onVpn = false, hasWifi = true, hasDefault = true, tryAlternate = true))
    }
}
