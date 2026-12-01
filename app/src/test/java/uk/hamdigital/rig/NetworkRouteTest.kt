package uk.hamdigital.rig

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkRouteTest {
    @Test fun vpnUsesDefaultNetwork() {
        assertEquals(NetworkRoutePreference.DEFAULT, chooseNetworkRoute(local = true, onVpn = true, hasWifi = true, hasDefault = true, tryAlternate = false))
    }

    @Test fun localRadioPrefersWifiThenFallsBackToDefault() {
        assertEquals(NetworkRoutePreference.WIFI, chooseNetworkRoute(local = true, onVpn = false, hasWifi = true, hasDefault = true, tryAlternate = false))
        assertEquals(NetworkRoutePreference.DEFAULT, chooseNetworkRoute(local = true, onVpn = false, hasWifi = true, hasDefault = true, tryAlternate = true))
    }

    @Test fun publicRadioUsesDefaultNetwork() {
        assertEquals(NetworkRoutePreference.DEFAULT, chooseNetworkRoute(local = false, onVpn = false, hasWifi = true, hasDefault = true, tryAlternate = false))
    }

    @Test fun statusLabelUsesGatewayAndActualRoute() {
        assertEquals("RS-BA1 网关 · WiFi", routeDisplayNameFor(gateway = true, route = "WiFi"))
        assertEquals("直连 · 有线网络", routeDisplayNameFor(gateway = false, route = "有线网络"))
        assertEquals("IC-7300 · RS-BA1 网关 · WiFi", audioSourceLabelFor("IC-7300", gateway = true, route = "WiFi"))
        assertEquals("IC-9700 · 直连 · 有线网络", audioSourceLabelFor("IC-9700", gateway = false, route = "有线网络"))
    }
}
