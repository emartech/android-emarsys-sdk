package com.emarsys.mobileengage.iam

import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ActivityScenario
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.mobileengage.di.setupMobileEngageComponent
import com.emarsys.mobileengage.di.tearDownMobileEngageComponent
import com.emarsys.mobileengage.fake.FakeMobileEngageDependencyContainer
import com.emarsys.mobileengage.iam.dialog.IamDialog
import com.emarsys.mobileengage.iam.dialog.IamDialogProvider
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridge
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridgeFactory
import com.emarsys.mobileengage.iam.jsbridge.JSCommandFactory
import com.emarsys.mobileengage.iam.jsbridge.JSCommandFactoryProvider
import com.emarsys.mobileengage.iam.webview.IamWebView
import com.emarsys.mobileengage.iam.webview.IamWebViewFactory
import com.emarsys.testUtil.fake.FakeActivity
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class OverlayInAppPresenterAsyncShowRegressionTest {
    private lateinit var realHandlers: ConcurrentHandlerHolder
    private lateinit var inlineMainHandlers: ConcurrentHandlerHolder
    private lateinit var timestampProvider: TimestampProvider
    private lateinit var webViewFactory: IamWebViewFactory
    private lateinit var watchdog: TestCurrentActivityWatchdog
    private lateinit var scenario: ActivityScenario<FakeActivity>
    private lateinit var dialog: IamDialog
    private lateinit var presenter: OverlayInAppPresenter

    @Before
    fun setUp() {
        realHandlers = ConcurrentHandlerHolderFactory.create()
        inlineMainHandlers = mockk(relaxed = true) {
            every { postOnMain(any()) } answers { firstArg<Runnable>().run() }
            every { coreHandler } returns realHandlers.coreHandler
            every { uiHandler } returns realHandlers.uiHandler
        }
        timestampProvider = mockk(relaxed = true)
        val jsBridge = mockk<IamJsBridge>(relaxed = true)
        val jsBridgeFactory = mockk<IamJsBridgeFactory>(relaxed = true) { every { createJsBridge(any()) } returns jsBridge }
        val jsCommandFactory = mockk<JSCommandFactory>(relaxed = true)
        val jsCommandFactoryProvider = mockk<JSCommandFactoryProvider>(relaxed = true) { every { provide() } returns jsCommandFactory }
        watchdog = TestCurrentActivityWatchdog(realHandlers.coreHandler)
        scenario = ActivityScenario.launch(FakeActivity::class.java)
        scenario.onActivity { activity ->
            val webView = IamWebView(realHandlers, jsBridgeFactory, jsCommandFactory, activity)
            webViewFactory = object : IamWebViewFactory(jsBridgeFactory, jsCommandFactoryProvider, realHandlers) {
                override fun create(context: Context): IamWebView = webView
            }
            watchdog.currentActivity = activity
        }
        setupMobileEngageComponent(
            FakeMobileEngageDependencyContainer(
                timestampProvider = timestampProvider,
                webViewFactory = webViewFactory,
                jsCommandFactoryProvider = jsCommandFactoryProvider,
                iamJsBridgeFactory = jsBridgeFactory,
                concurrentHandlerHolder = realHandlers,
                currentActivityProvider = mockk(relaxed = true)
            )
        )
        dialog = IamDialog(timestampProvider, webViewFactory)
        val dialogProvider = mockk<IamDialogProvider> { every { provideDialog(any(), any(), any(), any()) } returns dialog }
        presenter = OverlayInAppPresenter(inlineMainHandlers, dialogProvider, timestampProvider, watchdog)
    }

    @After
    fun tearDown() {
        try {
            scenario.close()
        } finally {
            tearDownMobileEngageComponent()
            shutdownTestHandlers(realHandlers)
        }
    }

    @Test
    fun present_doesNotCreateTheDialogInsideItsOwnMainThreadMessage_butStillShowsIt() {
        val addedDuringPresent = AtomicReference<Boolean>()
        val fragmentManager = AtomicReference<androidx.fragment.app.FragmentManager>()
        scenario.onActivity { activity ->
            fragmentManager.set((activity as FragmentActivity).supportFragmentManager)
            presenter.present("campaign", "sid", "url", "request", 0L, "<html><body>Hello</body></html>", null)
            addedDuringPresent.set(fragmentManager.get().findFragmentByTag(IamDialog.TAG) != null)
        }

        addedDuringPresent.get() shouldBe false
        awaitOnMain { fragmentManager.get().findFragmentByTag(IamDialog.TAG) === dialog } shouldBe true
    }

    @Test
    fun secondPresent_whileTheFirstTransactionIsPending_doesNotAddASecondDialog() {
        val fragmentManager = AtomicReference<androidx.fragment.app.FragmentManager>()
        val secondCompleted = CountDownLatch(1)
        scenario.onActivity { activity ->
            fragmentManager.set((activity as FragmentActivity).supportFragmentManager)
            presenter.present("campaign", "sid", "url", "request", 0L, "<html><body>First</body></html>", null)
            presenter.present("campaign2", "sid2", "url2", "request2", 0L, "<html><body>Second</body></html>") {
                secondCompleted.countDown()
            }
        }

        secondCompleted.await(2, TimeUnit.SECONDS) shouldBe true
        awaitOnMain { fragmentManager.get().findFragmentByTag(IamDialog.TAG) === dialog } shouldBe true
        Thread.sleep(500)
        awaitOnMain { fragmentManager.get().fragments.count { it.tag == IamDialog.TAG } == 1 } shouldBe true
    }

    @Test
    fun activityFinishedRightAfterPresent_doesNotBlockLaterPresentations() {
        scenario.onActivity { activity ->
            presenter.present("campaign", "sid", "url", "request", 0L, "<html><body>First</body></html>", null)
            activity.finish()
        }
        Thread.sleep(1500)
        val nextScenario = ActivityScenario.launch(FakeActivity::class.java)
        val fragmentManager = AtomicReference<androidx.fragment.app.FragmentManager>()
        try {
            nextScenario.onActivity { activity ->
                watchdog.currentActivity = activity
                fragmentManager.set((activity as FragmentActivity).supportFragmentManager)
                presenter.present("campaign2", "sid2", "url2", "request2", 0L, "<html><body>Second</body></html>", null)
            }
            var shown = false
            val deadline = System.currentTimeMillis() + 5000
            while (!shown && System.currentTimeMillis() < deadline) {
                val result = AtomicReference(false)
                nextScenario.onActivity { result.set(fragmentManager.get().findFragmentByTag(IamDialog.TAG) != null) }
                shown = result.get()
                if (!shown) Thread.sleep(100)
            }
            shown shouldBe true
        } finally {
            nextScenario.close()
        }
    }

    private fun awaitOnMain(condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val result = AtomicReference(false)
            val done = CountDownLatch(1)
            scenario.onActivity { result.set(condition()); done.countDown() }
            done.await(1, TimeUnit.SECONDS)
            if (result.get()) return true
            Thread.sleep(50)
        }
        return false
    }
}
