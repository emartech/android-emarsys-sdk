package com.emarsys.mobileengage.iam

import android.app.Activity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.LifecycleRegistry
import androidx.test.platform.app.InstrumentationRegistry
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.core.util.log.entry.InAppLoadingTime
import com.emarsys.mobileengage.iam.dialog.IamDialog
import com.emarsys.mobileengage.iam.dialog.IamDialogProvider
import com.emarsys.mobileengage.iam.webview.MessageLoadedListener
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private class TestFragmentActivity(private val manager: FragmentManager) : FragmentActivity() {
    override fun getSupportFragmentManager(): FragmentManager = manager
}

class OverlayInAppPresenterTest {
    private lateinit var handlers: ConcurrentHandlerHolder
    private lateinit var dialog: IamDialog
    private lateinit var timestampProvider: TimestampProvider
    private lateinit var watchdog: TestCurrentActivityWatchdog
    private lateinit var presenter: OverlayInAppPresenter

    @Before
    fun setUp() {
        handlers = ConcurrentHandlerHolderFactory.create()
        dialog = mock()
        whenever(dialog.lifecycle).thenReturn(LifecycleRegistry.createUnsafe(dialog))
        val provider = mock<IamDialogProvider>()
        whenever(provider.provideDialog(any(), any(), any(), any())).thenReturn(dialog)
        timestampProvider = mock()
        watchdog = TestCurrentActivityWatchdog(handlers.coreHandler)
        presenter = OverlayInAppPresenter(handlers, provider, timestampProvider, watchdog)
    }

    @After
    fun tearDown() {
        shutdownTestHandlers(handlers)
    }

    private fun availableActivity(manager: FragmentManager = mock()): FragmentManager {
        val activity = AtomicReference<Activity>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { activity.set(TestFragmentActivity(manager)) }
        watchdog.currentActivity = activity.get()
        return manager
    }

    private fun present(startTimestamp: Long = 0L, listener: MessageLoadedListener = MessageLoadedListener {}) {
        presenter.present("1", "testSid", "https://www.emarsys.com", "requestId", startTimestamp,
            "<html><body><p>Hello</p></body></html>", listener)
    }

    private fun await(latch: CountDownLatch) {
        assertTrue("Presenter callback did not arrive", latch.await(5, TimeUnit.SECONDS))
    }

    private fun drainMain() {
        val done = CountDownLatch(1)
        assertTrue(handlers.uiHandler.post { done.countDown() })
        await(done)
    }

    @Test
    fun testPresent_shouldShowDialog_evenWhen_loadInAppDoesNotInvokeListenerSynchronously() {
        availableActivity()
        val shown = CountDownLatch(1)
        doAnswer { shown.countDown(); null }.whenever(dialog).show(any<FragmentManager>(), any())

        present()

        await(shown)
        verify(dialog).show(any<FragmentManager>(), any())
    }

    @Test
    fun testPresent_shouldCallLoadInApp_beforeShow() {
        availableActivity()
        val shown = CountDownLatch(1)
        doAnswer { shown.countDown(); null }.whenever(dialog).show(any<FragmentManager>(), any())

        present()

        await(shown)
        inOrder(dialog) {
            verify(dialog).loadInApp(any(), any(), any(), any())
            verify(dialog).show(any<FragmentManager>(), any())
        }
    }

    @Test
    fun testPresent_shouldCallCallback_andRecordLoadingTime_whenPageLoadedListenerFires() {
        availableActivity()
        val done = CountDownLatch(1)
        whenever(timestampProvider.provideTimestamp()).thenReturn(99L)
        doAnswer { it.getArgument<MessageLoadedListener>(2).onMessageLoaded(); null }
            .whenever(dialog).loadInApp(any(), any(), any(), any())

        present(42L, MessageLoadedListener { done.countDown() })

        await(done)
        verify(dialog).setInAppLoadingTime(InAppLoadingTime(42L, 99L))
    }

    @Test
    fun testPresent_shouldNotShowDialog_whenActivity_isUsed() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { watchdog.currentActivity = Activity() }
        val done = CountDownLatch(1)

        present(listener = MessageLoadedListener { done.countDown() })

        await(done)
        drainMain()
        verify(dialog, never()).show(any<FragmentManager>(), any())
    }

    @Test
    fun testPresent_shouldNotShowDialog_whenAnotherDialog_isAlreadyShown() {
        val manager = mock<FragmentManager>()
        whenever(manager.findFragmentByTag(IamDialog.TAG)).thenReturn(mock<Fragment>())
        availableActivity(manager)
        val done = CountDownLatch(1)

        present(listener = MessageLoadedListener { done.countDown() })

        await(done)
        drainMain()
        verify(dialog, never()).show(any<FragmentManager>(), any())
    }

    @Test
    fun testPresent_shouldNotShowDialog_whenFragmentManager_isInSavedState() {
        val manager = mock<FragmentManager>()
        whenever(manager.isStateSaved).thenReturn(true)
        availableActivity(manager)
        val done = CountDownLatch(1)

        present(listener = MessageLoadedListener { done.countDown() })

        await(done)
        drainMain()
        verify(dialog, never()).show(any<FragmentManager>(), any())
    }
}
