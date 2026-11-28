package com.tripperbridge.ota

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkCallMonitorTest {

    @Test
    fun recordsAndClearsNetworkCalls() {
        NetworkCallMonitor.clear()
        assertEquals(0, NetworkCallMonitor.calls.value.size)

        NetworkCallMonitor.record(
            NetworkCallEntry(
                method = "GET",
                url = "https://github.com/example/repo/releases/latest/download/version.json",
                statusCode = 200,
                bytesTransferred = 256,
                durationMs = 95,
                outcome = "Up to date"
            )
        )
        assertEquals(1, NetworkCallMonitor.calls.value.size)

        NetworkCallMonitor.clear()
        assertEquals(0, NetworkCallMonitor.calls.value.size)
    }

    @Test
    fun allowsOnlyHttpsGitHubHosts() {
        assertTrue(GitHubUrlGuard.isAllowed("https://github.com/user/repo/releases/latest/download/version.json"))
        assertTrue(GitHubUrlGuard.isAllowed("https://objects.githubusercontent.com/github-production-release-asset/app.apk"))
        assertFalse(GitHubUrlGuard.isAllowed("http://github.com/user/repo/version.json"))
        assertFalse(GitHubUrlGuard.isAllowed("https://evil.example.com/app.apk"))
    }
}
