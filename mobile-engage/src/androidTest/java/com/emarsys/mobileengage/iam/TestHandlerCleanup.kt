package com.emarsys.mobileengage.iam

import com.emarsys.core.handler.ConcurrentHandlerHolder

internal fun shutdownTestHandlers(handlers: ConcurrentHandlerHolder) {
    val loopers = listOf(handlers.coreLooper, handlers.networkLooper, handlers.backgroundLooper).distinct()
    loopers.forEach { it.quitSafely() }
    loopers.forEach {
        it.thread.join(10_000)
        check(!it.thread.isAlive) { "Test handler thread did not stop: ${it.thread.name}" }
    }
}
