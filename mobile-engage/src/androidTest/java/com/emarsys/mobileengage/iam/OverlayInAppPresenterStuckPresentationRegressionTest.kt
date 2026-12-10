package com.emarsys.mobileengage.iam

import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.emarsys.core.activity.TransitionSafeCurrentActivityWatchdog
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
import com.emarsys.mobileengage.iam.model.InAppMetaData
import com.emarsys.mobileengage.iam.webview.IamWebView
import com.emarsys.mobileengage.iam.webview.IamWebViewFactory
import com.emarsys.mobileengage.iam.webview.MessageLoadedListener
import com.emarsys.testUtil.fake.FakeActivity
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private class ControllableIamWebView(
    handlers: ConcurrentHandlerHolder,
    jsBridgeFactory: IamJsBridgeFactory,
    commandFactory: JSCommandFactory,
    context: Context,
    private val pageLoadCompletes: AtomicBoolean
) : IamWebView(handlers, jsBridgeFactory, commandFactory, context) {
    override fun load(html: String, inAppMetaData: InAppMetaData, messageLoadedListener: MessageLoadedListener) {
        if (pageLoadCompletes.get()) messageLoadedListener.onMessageLoaded()
    }
}

class OverlayInAppPresenterStuckPresentationRegressionTest {
    private lateinit var handlers: ConcurrentHandlerHolder
    private lateinit var watchdog: TransitionSafeCurrentActivityWatchdog
    private lateinit var scenario: ActivityScenario<FakeActivity>
    private lateinit var presenter: OverlayInAppPresenter
    private val pageLoadCompletes = AtomicBoolean(false)
    private val dialogs = mutableListOf<IamDialog>()

    @Before
    fun setUp() {
        handlers = ConcurrentHandlerHolderFactory.create()
        val timestampProvider = mockk<TimestampProvider>(relaxed = true)
        val jsBridgeFactory = mockk<IamJsBridgeFactory>(relaxed = true) {
            every { createJsBridge(any()) } returns mockk<IamJsBridge>(relaxed = true)
        }
        val jsCommandFactory = mockk<JSCommandFactory>(relaxed = true)
        val webViewFactory = object : IamWebViewFactory(mockk(relaxed = true), mockk(relaxed = true), handlers) {
            override fun create(context: Context): IamWebView =
                ControllableIamWebView(handlers, jsBridgeFactory, jsCommandFactory, context, pageLoadCompletes)
        }
        watchdog = mockk(relaxed = true)
        setupMobileEngageComponent(
            FakeMobileEngageDependencyContainer(
                timestampProvider = timestampProvider,
                webViewFactory = webViewFactory,
                jsCommandFactoryProvider = mockk<JSCommandFactoryProvider>(relaxed = true),
                iamJsBridgeFactory = jsBridgeFactory,
                concurrentHandlerHolder = handlers,
                currentActivityProvider = mockk(relaxed = true)
            )
        )
        val dialogProvider = mockk<IamDialogProvider> {
            every { provideDialog(any(), any(), any(), any()) } answers {
                IamDialog(timestampProvider, webViewFactory).also { synchronized(dialogs) { dialogs.add(it) } }
            }
        }
        presenter = OverlayInAppPresenter(handlers, dialogProvider, timestampProvider, watchdog)
        scenario = launch()
    }

    @After
    fun tearDown() {
        scenario.close()
        tearDownMobileEngageComponent()
    }

    @Test
    fun dialogDismissedBeforeItsPageLoaded_laterPresentStillShowsADialog() {
        val firstCompleted = AtomicInteger()
        present(scenario) { firstCompleted.incrementAndGet() }
        awaitDialogAdded(scenario) shouldBe true

        scenario.onActivity { dialogs.last().dismiss() }

        awaitTrue { firstCompleted.get() == 1 } shouldBe true
        present(scenario)
        awaitDialogAdded(scenario) shouldBe true
    }

    @Test
    fun activityFinishedBeforeThePageLoaded_laterPresentStillShowsADialog() {
        val firstCompleted = AtomicInteger()
        present(scenario) { firstCompleted.incrementAndGet() }
        awaitDialogAdded(scenario) shouldBe true

        scenario.onActivity { it.finish() }

        awaitTrue { firstCompleted.get() == 1 } shouldBe true
        val next = launch()
        try {
            present(next)
            awaitDialogAdded(next) shouldBe true
        } finally {
            next.close()
        }
    }

    @Test
    fun presentWhileActivityStateIsSaved_completesTheAttempt_andLaterPresentStillShows() {
        scenario.moveToState(Lifecycle.State.CREATED)
        val firstCompleted = AtomicInteger()

        present(scenario) { firstCompleted.incrementAndGet() }

        awaitTrue { firstCompleted.get() == 1 } shouldBe true
        scenario.moveToState(Lifecycle.State.RESUMED)
        present(scenario)
        awaitDialogAdded(scenario) shouldBe true
    }

    @Test
    fun pageLoadedThenDialogDismissed_completesTheAttemptExactlyOnce() {
        pageLoadCompletes.set(true)
        val completed = AtomicInteger()
        present(scenario) { completed.incrementAndGet() }
        awaitDialogAdded(scenario) shouldBe true
        awaitTrue { completed.get() == 1 } shouldBe true

        scenario.onActivity { dialogs.last().dismiss() }
        Thread.sleep(1000)

        completed.get() shouldBe 1
    }

    private fun launch(): ActivityScenario<FakeActivity> = ActivityScenario.launch(FakeActivity::class.java).also { next ->
        next.onActivity { activity -> every { watchdog.activity() } returns activity }
    }

    private fun present(target: ActivityScenario<FakeActivity>, listener: MessageLoadedListener? = null) {
        target.onActivity {
            presenter.present("campaign", "sid", "url", "request", 0L, "<html><body>Hello</body></html>", listener)
        }
    }

    private fun awaitDialogAdded(target: ActivityScenario<FakeActivity>): Boolean = awaitTrue {
        val fragmentManager = AtomicReference<FragmentManager>()
        target.onActivity { fragmentManager.set((it as FragmentActivity).supportFragmentManager) }
        val result = AtomicBoolean(false)
        target.onActivity { result.set(fragmentManager.get().findFragmentByTag(IamDialog.TAG) != null) }
        result.get()
    }

    private fun awaitTrue(condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(100)
        }
        return false
    }
}
