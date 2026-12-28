package com.expressive.files

import org.junit.Assert.*
import org.junit.Test

class NetworkPermissionTest {
    @Test fun olderAndroidTargetBelow37OrExistingPermissionDoesNotPrompt() {
        val gate = NetworkPermissionGate()
        var starts = 0
        assertFalse(gate.request(sdk = 36, targetSdk = 37, granted = false) { starts++ })
        assertFalse(gate.request(sdk = 37, targetSdk = 36, granted = false) { starts++ })
        assertFalse(gate.request(sdk = 37, targetSdk = 37, granted = true) { starts++ })
        assertEquals(3, starts)
    }

    @Test fun denialDiscardsActionAndGrantResumesOnlyOnce() {
        val gate = NetworkPermissionGate()
        var starts = 0
        assertTrue(gate.request(sdk = 37, targetSdk = 37, granted = false) { starts++ })
        assertFalse(gate.request(sdk = 37, targetSdk = 37, granted = false) { starts += 100 })
        gate.finish(false)
        gate.finish(true)
        assertEquals(0, starts)
        assertTrue(gate.request(sdk = 37, targetSdk = 37, granted = false) { starts++ })
        gate.finish(true)
        gate.finish(true)
        assertEquals(1, starts)
    }
}
