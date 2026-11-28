package com.tripperbridge.ble

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GattWriteQueueTest {

    @Test
    fun enqueueSerializesConcurrentWritesInStrictOrder() = runTest {
        val queue = GattWriteQueue(operationTimeoutMs = 1_000L)
        val events = mutableListOf<String>()

        val first = async {
            queue.enqueue {
                events += "start-1"
                true
            }
        }
        delay(20)
        val second = async {
            queue.enqueue {
                events += "start-2"
                true
            }
        }
        delay(20)

        // Second write must not begin until first callback completes
        assertEquals(listOf("start-1"), events)
        queue.onOperationComplete(0)
        assertTrue(first.await())

        delay(20)
        assertEquals(listOf("start-1", "start-2"), events)
        queue.onOperationComplete(0)
        assertTrue(second.await())
    }

    @Test
    fun enqueueReturnsFalseOnTimeoutAndAllowsSubsequentWrites() = runTest {
        val queue = GattWriteQueue(operationTimeoutMs = 50L)

        val timedOut = queue.enqueue { true }
        assertFalse(timedOut)

        val next = async { queue.enqueue { true } }
        delay(10)
        queue.onOperationComplete(0)
        assertTrue(next.await())
    }
}
