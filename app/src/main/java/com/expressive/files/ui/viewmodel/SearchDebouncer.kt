package com.expressive.files.ui.viewmodel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Called from the UI thread. One job owns both the debounce delay and the search. */
internal class SearchDebouncer<Req : Any, Res>(
    private val scope: CoroutineScope,
    private val debounceMillis: Long,
    private val isBlank: (Req) -> Boolean,
    private val requestIdentity: (Req) -> Any,
    private val onStart: (Req) -> Unit,
    private val onCleared: (Req) -> Unit,
    private val execute: suspend (Req) -> Res,
    private val onResult: (Req, Res) -> Unit,
    private val onError: (Req, Throwable) -> Unit = { _, _ -> }
) {
    private var pending: Job? = null
    private var lastIdentity: Any? = null
    private var closed = false

    fun update(request: Req) = schedule(request, immediate = false)
    fun submitNow(request: Req) = schedule(request, immediate = true)

    private fun schedule(request: Req, immediate: Boolean) {
        if (closed) return
        if (isBlank(request)) {
            invalidate()
            onCleared(request)
            return
        }
        val identity = requestIdentity(request)
        if (!immediate && identity == lastIdentity) return
        invalidate()
        lastIdentity = identity
        pending = scope.launch {
            try {
                if (!immediate) delay(debounceMillis)
                onStart(request)
                val result = execute(request)
                ensureActive()
                onResult(request, result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                lastIdentity = null
                onError(request, failure)
            }
        }
    }

    fun invalidate() {
        pending?.cancel()
        pending = null
        lastIdentity = null
    }

    fun close() {
        closed = true
        invalidate()
    }
}
