package com.emarsys.core.connection

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.test.filters.SdkSuppress
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.testUtil.ConnectionTestUtils.getContextMockWithAppContextWithConnectivityManager
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@SdkSuppress(minSdkVersion = Build.VERSION_CODES.P)
class ConnectionWatchDogMainThreadRegressionTest {
    private lateinit var concurrentHandlerHolder: ConcurrentHandlerHolder
    private lateinit var contextMock: Context
    private lateinit var manager: ConnectivityManager
    private lateinit var listener: ConnectionChangeListener
    private lateinit var watchDog: ConnectionWatchDog

    @Before
    fun setUp() {
        concurrentHandlerHolder = ConcurrentHandlerHolderFactory.create()
        contextMock = getContextMockWithAppContextWithConnectivityManager(true, NetworkCapabilities.TRANSPORT_WIFI)
        manager = contextMock.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        listener = mockk(relaxed = true)
        watchDog = ConnectionWatchDog(contextMock, concurrentHandlerHolder)
    }

    @After
    fun tearDown() {
        concurrentHandlerHolder.coreLooper.quitSafely()
        concurrentHandlerHolder.networkLooper.quitSafely()
        concurrentHandlerHolder.backgroundLooper.quitSafely()
    }

    @Test
    fun registerReceiverCalledOnMain_registersNetworkCallbackOffMain() {
        val registrationThread = AtomicReference<Thread?>()
        val registered = CountDownLatch(1)
        every { manager.registerNetworkCallback(any(), any<ConnectivityManager.NetworkCallback>(), any()) } answers {
            registrationThread.set(Thread.currentThread())
            registered.countDown()
        }

        val returned = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            watchDog.registerReceiver(listener)
            returned.countDown()
        }

        returned.await(2, TimeUnit.SECONDS) shouldBe true
        registered.await(2, TimeUnit.SECONDS) shouldBe true
        (registrationThread.get() === Looper.getMainLooper().thread) shouldBe false
        registrationThread.get() shouldBe concurrentHandlerHolder.backgroundLooper.thread
    }

    @Test
    fun repeatedIdenticalCapabilityChanges_notifyListenerOnce() {
        val network = manager.activeNetwork!!
        val capabilities = manager.getNetworkCapabilities(network)!!
        watchDog.registerReceiver(listener)

        repeat(5) { watchDog.onCapabilitiesChanged(network, capabilities) }

        verify(exactly = 1) { listener.onConnectionChanged(any(), any()) }
    }

    @Test
    fun changedConnectivity_isStillNotified() {
        val network = manager.activeNetwork!!
        val capabilities = manager.getNetworkCapabilities(network)!!
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns true
        watchDog.registerReceiver(listener)

        watchDog.onCapabilitiesChanged(network, capabilities)
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns false
        watchDog.onCapabilitiesChanged(network, capabilities)
        watchDog.onCapabilitiesChanged(network, capabilities)
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns true
        watchDog.onCapabilitiesChanged(network, capabilities)

        verify(exactly = 1) { listener.onConnectionChanged(ConnectionState.CONNECTED, false) }
        verify(exactly = 2) { listener.onConnectionChanged(ConnectionState.CONNECTED, true) }
    }
}
