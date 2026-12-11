package com.emarsys.mobileengage.iam.dialog

import android.os.Bundle
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.testing.EmptyFragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.core.provider.uuid.UUIDProvider
import com.emarsys.mobileengage.di.setupMobileEngageComponent
import com.emarsys.mobileengage.di.tearDownMobileEngageComponent
import com.emarsys.mobileengage.fake.FakeMobileEngageDependencyContainer
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridge
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridgeFactory
import com.emarsys.mobileengage.iam.jsbridge.JSCommandFactory
import com.emarsys.mobileengage.iam.webview.IamWebView
import com.emarsys.mobileengage.iam.webview.IamWebViewFactory
import com.emarsys.testUtil.ExtensionTestUtils.runOnMain
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.whenever
import java.util.concurrent.CountDownLatch

class IamDialogDismisserTest {

    private companion object {
        const val CAMPAIGN_ID = "test-campaign"
        const val SID = "test-sid"
        const val URL = "https://www.emarsys.com"
        const val REQUEST_ID = "test-request-id"
    }

    private lateinit var mockTimestampProvider: TimestampProvider
    private lateinit var mockWebViewFactory: IamWebViewFactory
    private lateinit var iamDialog: IamDialog
    private var scenario: ActivityScenario<EmptyFragmentActivity>? = null

    @Before
    fun setUp() {
        mockTimestampProvider = mockk(relaxed = true)
        mockWebViewFactory = org.mockito.kotlin.mock()

        val mockUuidProvider: UUIDProvider = mockk(relaxed = true)
        every { mockUuidProvider.provideId() } returns "uuid"

        setupMobileEngageComponent(
            FakeMobileEngageDependencyContainer(
                timestampProvider = mockTimestampProvider,
                uuidProvider = mockUuidProvider,
                webViewFactory = mockWebViewFactory
            )
        )

        val jsBridgeFactory = mockk<IamJsBridgeFactory>(relaxed = true) {
            every { createJsBridge(any()) } returns mockk<IamJsBridge>(relaxed = true)
        }
        val jsCommandFactory = mockk<JSCommandFactory>(relaxed = true)
        val concurrentHandlerHolder = mockk<ConcurrentHandlerHolder>(relaxed = true)
        org.mockito.kotlin.doAnswer {
            IamWebView(concurrentHandlerHolder, jsBridgeFactory, jsCommandFactory, it.getArgument(0))
        }.whenever(mockWebViewFactory).create(org.mockito.kotlin.any())

        iamDialog = IamDialog(mockTimestampProvider, mockWebViewFactory)
    }

    @After
    fun tearDown() {
        tearDownMobileEngageComponent()
        scenario?.close()
        unmockkAll()
    }

    @Test
    fun testDismiss_doesNotThrow_whenStateSaved() {
        val fragmentManager = showDialogAndGetFragmentManager()

        scenario!!.moveToState(Lifecycle.State.CREATED)

        var caughtException: Exception? = null
        try {
            runOnMain {
                IamDialogDismisser.dismiss(fragmentManager)
            }
        } catch (e: IllegalStateException) {
            caughtException = e
        }

        caughtException shouldBe null
        scenario!!.moveToState(Lifecycle.State.RESUMED)
    }

    @Test
    fun testDismiss_removesDialog_whenStateNotSaved() {
        val fragmentManager = showDialogAndGetFragmentManager()

        runOnMain {
            IamDialogDismisser.dismiss(fragmentManager)
        }

        val dialogRemoved = runOnMain {
            fragmentManager.findFragmentByTag(IamDialog.TAG) == null
        }
        dialogRemoved shouldBe true
    }

    private fun showDialogAndGetFragmentManager(): FragmentManager {
        scenario = ActivityScenario.launch(EmptyFragmentActivity::class.java)
        val latch = CountDownLatch(1)
        lateinit var fragmentManager: FragmentManager

        scenario!!.onActivity { activity ->
            fragmentManager = activity.supportFragmentManager

            val bundle = Bundle().apply {
                putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
                putString(IamDialog.SID, SID)
                putString(IamDialog.URL, URL)
                putString(IamDialog.REQUEST_ID, REQUEST_ID)
            }
            iamDialog.arguments = bundle
            runOnMain {
                iamDialog.showNow(activity.supportFragmentManager, IamDialog.TAG)
            }
            latch.countDown()
        }
        latch.await()

        return fragmentManager
    }
}
