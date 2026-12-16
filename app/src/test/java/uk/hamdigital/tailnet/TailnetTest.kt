package uk.hamdigital.tailnet

import org.junit.Assert.*
import org.junit.Test

class TailnetTest {
    @Test fun signInUsesOnlyOfficialHttpsLinks() {
        assertTrue(trustedLoginUrl("https://login.tailscale.com/a/example"))
        assertTrue(trustedLoginUrl("https://controlplane.tailscale.com/a/example"))
        for (url in listOf("http://login.tailscale.com/a/example", "https://login.tailscale.com.example.org/",
            "https://user@login.tailscale.com/a/", "file:///tmp/", "https://login.tailscale.com:9000/", "", "garbage"))
            assertFalse(trustedLoginUrl(url))
    }

    @Test fun resolvedRadioIpIsStrictlyNumericNoSystemResolver() {
        assertArrayEquals(byteArrayOf(192.toByte(), 0, 2, 53), parseTailnetIp("192.0.2.53"))
        for (ip in listOf("radio", "1.2.3", "127.0.1.-1", "1.02.3.4", "1.2.3.256", "1.2.3.4:80", "1.2.3.4.5"))
            assertTrue(runCatching { parseTailnetIp(ip) }.isFailure)
    }

    @Test fun userMessagesDistinguishAccountAndNetworkProblems() {
        assertTrue(TailnetStatus("NeedsMachineAuth").description.contains("管理员"))
        assertTrue(TailnetStatus("NoRoute").description.contains("子网路由"))
        assertTrue(TailnetStatus("UnknownPeer").description.contains("设备"))
        assertFalse(TailnetStatus("NeedsLogin", loginUrl = "secret").description.contains("secret"))
    }
}
