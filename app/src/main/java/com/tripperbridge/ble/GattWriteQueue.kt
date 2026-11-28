package com.tripperbridge.ble

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android BluetoothGatt only permits one in-flight async GATT operation at a time.
 * This queue serializes writes/descriptor writes and awaits completion callbacks with a timeout.
 */
class GattWriteQueue(
    private val operationTimeoutMs: Long = 2_500L
) {
    private val mutex = Mutex()
    private var pendingCallback: CompletableDeferred<Int>? = null
    private val completionSignal = Channel<Int>(Channel.UNLIMITED)

    suspend fun enqueue(block: () -> Boolean): Boolean = mutex.withLock {
        val deferred = CompletableDeferred<Int>()
        pendingCallback = deferred
        val initiated = try {
            block()
        } catch (_: Throwable) {
            pendingCallback = null
            return@withLock false
        }
        if (!initiated) {
            pendingCallback = null
            return@withLock false
        }

        val status = withTimeoutOrNull(operationTimeoutMs) {
            deferred.await()
        }
        pendingCallback = null
        status == 0
    }

    fun onOperationComplete(status: Int) {
        pendingCallback?.complete(status)
        completionSignal.trySend(status)
    }

    fun reset() {
        pendingCallback?.cancel()
        pendingCallback = null
    }
}
