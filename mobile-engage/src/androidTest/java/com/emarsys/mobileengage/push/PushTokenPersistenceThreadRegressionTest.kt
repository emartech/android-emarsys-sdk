package com.emarsys.mobileengage.push

import android.os.Handler
import android.os.Looper
import com.emarsys.core.api.result.CompletionListener
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.request.RequestManager
import com.emarsys.core.request.model.RequestModel
import com.emarsys.core.storage.Storage
import com.emarsys.mobileengage.request.MobileEngageRequestModelFactory
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class PushTokenPersistenceThreadRegressionTest {
    private companion object {
        const val TOKEN = "pushToken"
    }

    private lateinit var concurrentHandlerHolder: ConcurrentHandlerHolder
    private lateinit var requestManager: RequestManager
    private lateinit var pushTokenStorage: Storage<String?>
    private lateinit var pushInternal: DefaultPushInternal
    private val submitted = slot<CompletionListener>()
    private val writeThread = AtomicReference<Thread?>()
    private val written = CountDownLatch(1)
    private val mainThread = Looper.getMainLooper().thread

    @Before
    fun setUp() {
        concurrentHandlerHolder = ConcurrentHandlerHolderFactory.create()
        requestManager = mockk(relaxed = true)
        every { requestManager.submit(any(), capture(submitted)) } returns Unit
        val requestModelFactory = mockk<MobileEngageRequestModelFactory> {
            every { createSetPushTokenRequest(TOKEN) } returns mockk<RequestModel>(relaxed = true)
        }
        pushTokenStorage = mockk(relaxed = true)
        every { pushTokenStorage.get() } returns null
        every { pushTokenStorage.set(TOKEN) } answers {
            writeThread.set(Thread.currentThread())
            written.countDown()
        }
        pushInternal = DefaultPushInternal(
            requestManager,
            concurrentHandlerHolder,
            requestModelFactory,
            mockk(relaxed = true),
            pushTokenStorage,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            true
        )
    }

    @After
    fun tearDown() {
        concurrentHandlerHolder.coreLooper.quitSafely()
        concurrentHandlerHolder.networkLooper.quitSafely()
        concurrentHandlerHolder.backgroundLooper.quitSafely()
    }

    @Test
    fun acknowledgedToken_isPersistedOffMain_andListenerCompletesOnMain() {
        val listenerThread = AtomicReference<Thread?>()
        val listenerError = AtomicReference<Throwable?>()
        val completed = CountDownLatch(1)

        pushInternal.setPushToken(TOKEN) { error ->
            listenerThread.set(Thread.currentThread())
            listenerError.set(error)
            completed.countDown()
        }
        deliverAcknowledgementOnMain(null)

        written.await(2, TimeUnit.SECONDS) shouldBe true
        completed.await(2, TimeUnit.SECONDS) shouldBe true
        (writeThread.get() === mainThread) shouldBe false
        writeThread.get() shouldBe concurrentHandlerHolder.coreLooper.thread
        listenerThread.get() shouldBe mainThread
        listenerError.get() shouldBe null
    }

    @Test
    fun failedPersistence_isReportedToListenerOnMain() {
        val failure = IllegalStateException("encrypted write failed")
        every { pushTokenStorage.set(TOKEN) } throws failure
        val listenerThread = AtomicReference<Thread?>()
        val listenerError = AtomicReference<Throwable?>()
        val completed = CountDownLatch(1)

        pushInternal.setPushToken(TOKEN) { error ->
            listenerThread.set(Thread.currentThread())
            listenerError.set(error)
            completed.countDown()
        }
        deliverAcknowledgementOnMain(null)

        completed.await(2, TimeUnit.SECONDS) shouldBe true
        listenerThread.get() shouldBe mainThread
        listenerError.get() shouldBe failure
    }

    @Test
    fun requestError_skipsPersistence_andIsReportedOnMain() {
        val requestError = IllegalArgumentException("request failed")
        val listenerThread = AtomicReference<Thread?>()
        val listenerError = AtomicReference<Throwable?>()
        val completed = CountDownLatch(1)

        pushInternal.setPushToken(TOKEN) { error ->
            listenerThread.set(Thread.currentThread())
            listenerError.set(error)
            completed.countDown()
        }
        deliverAcknowledgementOnMain(requestError)

        completed.await(2, TimeUnit.SECONDS) shouldBe true
        listenerThread.get() shouldBe mainThread
        listenerError.get() shouldBe requestError
        written.count shouldBe 1L
    }

    private fun deliverAcknowledgementOnMain(error: Throwable?) {
        submitted.isCaptured shouldBe true
        val delivered = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            submitted.captured.onCompleted(error)
            delivered.countDown()
        }
        delivered.await(2, TimeUnit.SECONDS) shouldBe true
    }
}
