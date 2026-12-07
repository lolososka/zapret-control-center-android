package io.github.dovecoteescapee.byedpi

import io.github.dovecoteescapee.byedpi.core.ByeDpiProxyUIPreferences
import io.github.dovecoteescapee.byedpi.core.Socks5Health
import io.github.dovecoteescapee.byedpi.core.StrategyProbeProxyRunner
import io.github.dovecoteescapee.byedpi.core.StrategyProfiles
import io.github.dovecoteescapee.byedpi.services.appStatus
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyProbeProxyRunnerTest {
    @Test(timeout = 60_000L)
    fun allBuiltinMultiStageProfilesStartAndReleaseTheirListener() = runBlocking {
        val initial = appStatus
        val loopback = InetAddress.getByName("127.0.0.1")
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        val runner = StrategyProbeProxyRunner()
        try {
            StrategyProfiles.Profile.entries.filter { it.args != null }.forEach { profile ->
                ByeDpiProxyUIPreferences.HostsMode.entries.forEach { hostsMode ->
                    val prefs = StrategyProfiles.probePreferences(ByeDpiProxyUIPreferences(
                        ip = "127.0.0.1", port = port, hostsMode = hostsMode,
                        hosts = "example.invalid\nexample.org"), profile)
                    assertTrue("Native parser rejected ${profile.id}/$hostsMode", runner.start(prefs))
                    assertTrue(Socks5Health.awaitReady("127.0.0.1", port, 1_000))
                    runner.stop()
                    ServerSocket(port, 1, loopback).use { assertEquals(port, it.localPort) }
                    assertEquals(initial, appStatus)
                }
            }
        } finally { runner.shutdown() }
    }
    @Test(timeout = 20_000L)
    fun temporaryProxyIsReadyWithoutChangingAppStatusAndReleasesPort() = runBlocking {
        val loopbackHost = "127.0.0.1"
        val loopback = InetAddress.getByName(loopbackHost)
        val proxyPort = ServerSocket(0, 1, loopback).use { it.localPort }
        val initialAppStatus = appStatus
        val runner = StrategyProbeProxyRunner()

        try {
            assertTrue(
                runner.start(
                    ByeDpiProxyUIPreferences(
                        ip = loopbackHost,
                        port = proxyPort,
                        desyncUdp = false,
                        udpFakeCount = 0,
                    ),
                ),
            )
            assertTrue(Socks5Health.awaitReady(loopbackHost, proxyPort, 1_000L))
            assertEquals(initialAppStatus, appStatus)

            runner.stop()
            assertEquals(initialAppStatus, appStatus)

            ServerSocket(proxyPort, 1, loopback).use { rebound ->
                assertEquals(proxyPort, rebound.localPort)
            }
        } finally {
            runner.shutdown()
        }
    }
}
