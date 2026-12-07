package io.github.dovecoteescapee.byedpi

import io.github.dovecoteescapee.byedpi.core.ByeDpiProxyCmdPreferences
import io.github.dovecoteescapee.byedpi.core.ByeDpiProxyUIPreferences
import io.github.dovecoteescapee.byedpi.core.StrategyProfiles
import io.github.dovecoteescapee.byedpi.core.StrategyProbeCoordinator
import io.github.dovecoteescapee.byedpi.data.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyProfilesTest {
    @Test fun multiStageProfilesPreserveDomainListSemanticsAndListenLimits() {
        val hosts = "example.com\nexample.org"
        val onlyListed = ByeDpiProxyCmdPreferences.forProfile(ByeDpiProxyUIPreferences(
            ip = "127.0.0.2", port = 12080, maxConnections = 42,
            hostsMode = ByeDpiProxyUIPreferences.HostsMode.Blacklist, hosts = hosts), "-s1 -As -d1+s")
        assertEquals("127.0.0.2", onlyListed.listenIp)
        assertEquals(12080, onlyListed.listenPort)
        assertEquals(2, onlyListed.args.count { it == "-H" })
        assertEquals(2, onlyListed.args.count { it == ":$hosts" })
        val exempted = ByeDpiProxyCmdPreferences.forProfile(ByeDpiProxyUIPreferences(
            hostsMode = ByeDpiProxyUIPreferences.HostsMode.Whitelist, hosts = hosts), "-s1 -As -d1+s")
        val filter = exempted.args.indexOf("-H")
        assertEquals(":$hosts", exempted.args[filter + 1])
        assertEquals("-An", exempted.args[filter + 2])
        assertEquals("-s1", exempted.args[filter + 3])
    }
    @Test
    fun candidatePreferencesStayInMemoryAndPreserveConnectionSettings() {
        val base = ByeDpiProxyUIPreferences(
            ip = "127.0.0.7",
            port = 19080,
            maxConnections = 321,
            bufferSize = 24_000,
            defaultTtl = 42,
            noDomain = true,
            fakeSni = "probe.example",
            oobChar = "z",
            hostMixedCase = true,
            tlsRecordSplitPosition = 9,
            hostsMode = ByeDpiProxyUIPreferences.HostsMode.Blacklist,
            hosts = "example.com",
            tcpFastOpen = true,
            dropSack = true,
        )

        val candidate = StrategyProfiles.candidatePreferences(
            base,
            StrategyProfiles.Profile.Strong,
        )

        assertEquals("127.0.0.7", candidate.ip)
        assertEquals(19080, candidate.port)
        assertEquals(321, candidate.maxConnections)
        assertEquals(24_000, candidate.bufferSize)
        assertTrue(candidate.customTtl)
        assertEquals(42, candidate.defaultTtl)
        assertTrue(candidate.noDomain)
        assertEquals("probe.example", candidate.fakeSni)
        assertEquals('z'.code.toByte(), candidate.oobChar)
        assertTrue(candidate.hostMixedCase)
        assertEquals(ByeDpiProxyUIPreferences.HostsMode.Blacklist, candidate.hostsMode)
        assertEquals("example.com", candidate.hosts)
        assertTrue(candidate.tcpFastOpen)
        assertTrue(candidate.dropSack)

        assertEquals(ByeDpiProxyUIPreferences.DesyncMethod.Fake, candidate.desyncMethod)
        assertEquals(-1, candidate.splitPosition)
        assertTrue(candidate.tlsRecordSplit)
        assertEquals(1, candidate.tlsRecordSplitPosition)
        assertTrue(candidate.tlsRecordSplitAtSni)
        assertTrue(candidate.desyncUdp)
        assertEquals(1, candidate.udpFakeCount)
        assertFalse(candidate.splitAtHost)
    }

    @Test
    fun multiStageProfilesKeepListenAddressAndPassTheirChain() {
        val base = ByeDpiProxyUIPreferences(ip = "127.0.0.9", port = 20_080, maxConnections = 128)
        val probe = StrategyProfiles.probePreferences(base, StrategyProfiles.Profile.Layered)
        assertTrue(probe is ByeDpiProxyCmdPreferences)
        probe as ByeDpiProxyCmdPreferences
        assertEquals("127.0.0.9", probe.listenIp)
        assertEquals(20_080, probe.listenPort)
        val args = probe.args.toList()
        assertEquals("ciadpi", args.first())
        assertEquals("127.0.0.9", args[args.indexOf("-i") + 1])
        assertEquals("20080", args[args.indexOf("-p") + 1])
        assertEquals("128", args[args.indexOf("-c") + 1])
        // Fallback groups are what makes the profile survive a reset or TLS error.
        assertTrue(args.contains("-As"))
        assertTrue(args.count { it.startsWith("-d") || it.startsWith("-s") } >= 10)

        val single = StrategyProfiles.probePreferences(base, StrategyProfiles.Profile.Split)
        assertTrue(single is ByeDpiProxyUIPreferences)
    }

    @Test
    fun everyMultiStageProfileUsesOnlyFlagsTheEngineKnows() {
        val known = setOf('i', 'p', 'c', 'N', 'g', 'K', 'a', 'A', 'd', 's', 'o', 'q', 'f', 't',
            'b', 'r', 'S', 'M', 'Y', 'O', 'n', 'l')
        StrategyProfiles.Profile.entries.mapNotNull { it.args }.forEach { line ->
            line.split(' ').filter { it.startsWith("-") }.forEach { flag ->
                assertTrue("Unknown flag $flag in $line", flag.length >= 2 && flag[1] in known)
            }
        }
        assertTrue(StrategyProfiles.probeOrder.first().fresh)
        assertFalse(StrategyProfiles.Profile.Auto in StrategyProfiles.probeOrder)
    }

    @Test
    fun coordinatorKeepsOneProcessWideProbeAndRetainsPermissionRequest() {
        val request = StrategyProbeCoordinator.Request(
            mode = Mode.VPN,
            shouldRunAfterProbe = true,
        )
        StrategyProbeCoordinator.finish()
        try {
            assertTrue(StrategyProbeCoordinator.tryBegin(request))
            assertTrue(StrategyProbeCoordinator.isActive)
            assertTrue(StrategyProbeCoordinator.active.value)
            assertFalse(StrategyProbeCoordinator.tryBegin())
            assertEquals(request, StrategyProbeCoordinator.takePermissionRequest())
            assertEquals(null, StrategyProbeCoordinator.takePermissionRequest())
        } finally {
            StrategyProbeCoordinator.finish()
        }
        assertFalse(StrategyProbeCoordinator.isActive)
        assertFalse(StrategyProbeCoordinator.active.value)
        assertTrue(StrategyProbeCoordinator.tryBegin())
        StrategyProbeCoordinator.finish()
    }
}
