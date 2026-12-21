package com.expressive.files

import org.junit.Assert.*
import org.junit.Test

class NetworkPermissionTest {
    @Test fun olderAndroidOrExistingPermissionDoesNotPrompt() {
        val gate = NetworkPermissionGate()
        var starts = 0
        assertFalse(gate.request(36, false) { starts++ })
        assertFalse(gate.request(37, true) { starts++ })
        assertEquals(2, starts)
    }

    @Test fun denialDiscardsActionAndGrantResumesOnlyOnce() {
        val gate = NetworkPermissionGate()
        var starts = 0
        assertTrue(gate.request(37, false) { starts++ })
        assertFalse(gate.request(37, false) { starts += 100 })
        gate.finish(false)
        gate.finish(true)
        assertEquals(0, starts)
        assertTrue(gate.request(37, false) { starts++ })
        gate.finish(true)
        gate.finish(true)
        assertEquals(1, starts)
    }
}
