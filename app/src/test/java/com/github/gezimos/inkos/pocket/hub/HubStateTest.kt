package com.github.gezimos.inkos.pocket.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HubStateTest {
    @Test
    fun statusFollowsTheSession() {
        assertEquals("stopped", HubState().serverStatus)
        assertEquals("starting", HubState(starting = true).serverStatus)
        assertEquals("running", HubState(running = true, ip = "192.168.1.5", port = 8765).serverStatus)
        assertEquals("error", HubState(error = "Wi-Fi disconnected").serverStatus)
    }

    @Test
    fun addressExistsOnlyWhileRunning() {
        assertNull(HubState(ip = "192.168.1.5", port = 8765).url)
        assertEquals("http://192.168.1.5:8765", HubState(running = true, ip = "192.168.1.5", port = 8765).url)
    }

    @Test
    fun leaseIsLongerThanARefreshAndShorterThanForever() {
        assert(PocketHub.LEASE_MS > 60_000L && PocketHub.LEASE_MS <= 10 * 60_000L)
        assert(PocketHub.LEAVE_GRACE_MS in 1_000L..30_000L)
    }
}
