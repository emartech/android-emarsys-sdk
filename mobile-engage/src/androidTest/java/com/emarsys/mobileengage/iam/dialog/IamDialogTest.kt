package com.emarsys.mobileengage.iam.dialog

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.webkit.WebView
import android.widget.LinearLayout
import androidx.fragment.app.testing.EmptyFragmentActivity
import androidx.fragment.app.testing.FragmentScenario
import androidx.fragment.app.testing.launchFragment
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.provider.activity.CurrentActivityProvider
import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.core.provider.uuid.UUIDProvider
import com.emarsys.core.util.log.Logger
import com.emarsys.core.util.log.entry.AppEventLog
import com.emarsys.core.util.log.entry.InAppLoadingTime
import com.emarsys.core.util.log.entry.InAppLog
import com.emarsys.core.util.log.entry.OnScreenTime
import com.emarsys.mobileengage.di.mobileEngage
import com.emarsys.mobileengage.di.setupMobileEngageComponent
import com.emarsys.mobileengage.di.tearDownMobileEngageComponent
import com.emarsys.mobileengage.fake.FakeMobileEngageDependencyContainer
import com.emarsys.mobileengage.iam.dialog.action.OnDialogShownAction
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridge
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridgeFactory
import com.emarsys.mobileengage.iam.jsbridge.JSCommandFactory
import com.emarsys.mobileengage.iam.jsbridge.JSCommandFactoryProvider
import com.emarsys.mobileengage.iam.model.InAppMetaData
import com.emarsys.mobileengage.iam.webview.IamWebView
import com.emarsys.mobileengage.iam.webview.IamWebViewFactory
import com.emarsys.mobileengage.iam.webview.MessageLoadedListener
import com.emarsys.testUtil.ExtensionTestUtils.runOnMain
import com.emarsys.testUtil.InstrumentationRegistry.Companion.getTargetContext
import com.emarsys.testUtil.ReflectionTestUtils
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch

class IamDialogTest {
    private companion object {
        const val CAMPAIGN_ID = "id_value"
        const val SID = "testSid"
        const val URL = "https://www.emarsys.com"
        const val ON_SCREEN_TIME_KEY = "on_screen_time"
        const val CAMPAIGN_ID_KEY = "id"
        const val REQUEST_ID_KEY = "request_id"
    }

    private lateinit var mockTimestampProvider: TimestampProvider
    private lateinit var mockWebViewFactory: IamWebViewFactory
    private lateinit var mockJSCommandFactoryProvider: JSCommandFactoryProvider
    private lateinit var mockJSCommandFactory: JSCommandFactory
    private lateinit var mockJsBridgeFactory: IamJsBridgeFactory
    private lateinit var mockJsBridge: IamJsBridge
    private lateinit var mockConcurrentHandlerHolder: ConcurrentHandlerHolder
    private lateinit var mockCurrentActivityProvider: CurrentActivityProvider

    private lateinit var iamDialog: IamDialog
    private var scenario: ActivityScenario<EmptyFragmentActivity>? = null
    private lateinit var iamWebView: IamWebView

    @Before
    fun setUp() {
        mockTimestampProvider = mockk(relaxed = true)
        val mockUuidProvider: UUIDProvider = mockk(relaxed = true)
        every {
            mockUuidProvider.provideId()
        } returns "uuid"

        mockJsBridge = mockk(relaxed = true)
        mockJsBridgeFactory = mockk(relaxed = true)
        every {
            mockJsBridgeFactory.createJsBridge(any())
        } returns mockJsBridge

        mockJSCommandFactory = mockk(relaxed = true)
        mockJSCommandFactoryProvider = mockk(relaxed = true)
        every {
            mockJSCommandFactoryProvider.provide()
        } returns mockJSCommandFactory

        mockConcurrentHandlerHolder = mockk(relaxed = true)
        mockWebViewFactory = mockk(relaxed = true)
        mockCurrentActivityProvider = mockk(relaxed = true)
        setupMobileEngageComponent(
            FakeMobileEngageDependencyContainer(
                timestampProvider = mockTimestampProvider,
                uuidProvider = mockUuidProvider,
                webViewFactory = mockWebViewFactory,
                jsCommandFactoryProvider = mockJSCommandFactoryProvider,
                iamJsBridgeFactory = mockJsBridgeFactory,
                concurrentHandlerHolder = mockConcurrentHandlerHolder,
                currentActivityProvider = mockCurrentActivityProvider
            )
        )
        iamDialog = IamDialog(mockTimestampProvider, mockWebViewFactory)

        mockkStatic(Logger::class)
    }

    @After
    fun tearDown() {
        tearDownMobileEngageComponent()
        scenario?.close()
        unmockkAll()
    }

    private fun launchActivityIfNeeded() {
        if (scenario == null) {
            scenario = ActivityScenario.launch(EmptyFragmentActivity::class.java)
            val countDownLatch = CountDownLatch(1)
            scenario!!.onActivity { activity ->
                every {
                    mockCurrentActivityProvider.get()
                } answers {
                    activity
                }

                iamWebView = createWebView()
                countDownLatch.countDown()
            }
            countDownLatch.await()
        }
    }

    @Test
    fun testConstructor_forTimestampProvider() {
        val dialogTimestampProvider =
            ReflectionTestUtils.getInstanceField<TimestampProvider>(iamDialog, "timestampProvider")

        dialogTimestampProvider shouldBe mockTimestampProvider
    }

    @Test
    fun testCreate_shouldReturnIamDialogInstance() {
        val defaultIamDialog = IamDialog()

        defaultIamDialog shouldNotBe null
        iamDialog shouldNotBe null
        iamDialog::class.java shouldBe IamDialog::class.java
    }

    @Test
    fun testCreate_shouldInitializeDialog_withCampaignId() {
        val campaignId = "123456789"
        val bundle = Bundle()
        bundle.putString(IamDialog.CAMPAIGN_ID, campaignId)
        bundle.putString(IamDialog.SID, null)
        bundle.putString(IamDialog.URL, null)
        bundle.putString(IamDialog.REQUEST_ID, null)

        iamDialog.arguments = bundle

        val result = iamDialog.arguments

        result shouldNotBe null
        result!!.getString(CAMPAIGN_ID_KEY) shouldBe campaignId
    }

    @Test
    fun testCreate_shouldInitializeDialog_withRequestId() {
        val requestId = "requestId"
        val campaignId = "campaignId"
        val bundle = Bundle()
        bundle.putString(IamDialog.CAMPAIGN_ID, campaignId)
        bundle.putString(IamDialog.SID, null)
        bundle.putString(IamDialog.URL, null)
        bundle.putString(IamDialog.REQUEST_ID, requestId)

        iamDialog.arguments = bundle

        val result = iamDialog.arguments

        result shouldNotBe null
        result!!.getString(REQUEST_ID_KEY) shouldBe requestId
    }

    @Test
    fun testCreate_shouldInitializeDialog_withSid() {
        val requestId = "requestId"
        val campaignId = "campaignId"
        val bundle = Bundle()
        bundle.putString(IamDialog.CAMPAIGN_ID, campaignId)
        bundle.putString(IamDialog.SID, SID)
        bundle.putString(IamDialog.URL, null)
        bundle.putString(IamDialog.REQUEST_ID, requestId)

        iamDialog.arguments = bundle

        val result = iamDialog.arguments

        result shouldNotBe null
        result!!.getString("sid") shouldBe "testSid"
    }

    @Test
    fun testCreate_shouldInitializeDialog_withUrl() {
        val requestId = "requestId"
        val campaignId = "campaignId"
        val bundle = Bundle()
        bundle.putString(IamDialog.CAMPAIGN_ID, campaignId)
        bundle.putString(IamDialog.SID, SID)
        bundle.putString(IamDialog.URL, URL)
        bundle.putString(IamDialog.REQUEST_ID, requestId)

        iamDialog.arguments = bundle

        val result = iamDialog.arguments

        result shouldNotBe null
        result!!.getString("url") shouldBe "https://www.emarsys.com"
    }

    @Test
    fun testOnCreate_shouldCreateWebView_withFragmentActivity_whenActivityReferenceIsNull() {
        val fragmentScenario = launchFragment(initialState = Lifecycle.State.CREATED) {
            iamDialog
        }
        fragmentScenario.onFragment { fragment ->
            verify { mockWebViewFactory.create(fragment.activity!!) }
        }
    }

    @Test
    fun testCreate_shouldInitializeDialog_withOutRequestId() {
        val campaignId = "campaignId"
        val bundle = Bundle()
        bundle.putString(IamDialog.CAMPAIGN_ID, campaignId)
        bundle.putString(IamDialog.SID, SID)
        bundle.putString(IamDialog.URL, URL)
        bundle.putString(IamDialog.REQUEST_ID, null)

        iamDialog.arguments = bundle

        val result = iamDialog.arguments

        result shouldNotBe null
        result!!.getString(REQUEST_ID_KEY) shouldBe null
    }

    @Test
    fun testInitialization_setsDimAmountToZero() {
        launchActivityIfNeeded()

        every { mockWebViewFactory.create(any()) } returns iamWebView

        val bundle = Bundle()
        bundle.putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
        bundle.putString(IamDialog.SID, SID)
        bundle.putString(IamDialog.URL, URL)
        bundle.putString(IamDialog.REQUEST_ID, null)
        val fragmentScenario = launchFragment(bundle, initialState = Lifecycle.State.CREATED) {
            iamDialog
        }
        displayDialog(fragmentScenario)
        fragmentScenario.onFragment {
            val expected = 0.0f
            val actual = it.dialog!!.window!!.attributes.dimAmount
            org.junit.Assert.assertEquals(expected.toDouble(), actual.toDouble(), 0.0000001)
        }
    }

    @Test
    fun testInitialization_setsDialogToFullscreen() {
        launchActivityIfNeeded()

        every { mockWebViewFactory.create(any()) } returns iamWebView

        val bundle = Bundle()
        bundle.putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
        bundle.putString(IamDialog.SID, SID)
        bundle.putString(IamDialog.URL, URL)
        bundle.putString(IamDialog.REQUEST_ID, null)

        val fragmentScenario = launchFragment(bundle, initialState = Lifecycle.State.CREATED) {
            iamDialog
        }

        fragmentScenario.onFragment {
            fragmentScenario.moveToState(Lifecycle.State.STARTED)
            fragmentScenario.moveToState(Lifecycle.State.RESUMED)

            val windowWidth = it.activity!!.window.decorView.measuredWidth
            val windowHeight = it.activity!!.window.decorView.measuredHeight

            val dialogWidth = it.view!!.layoutParams.width
            val dialogHeight = it.view!!.layoutParams.height

            windowHeight shouldBeGreaterThan 0
            windowWidth shouldBeGreaterThan 0
            dialogHeight shouldBe -1
            dialogWidth shouldBe -1
        }
    }

    @Test
    fun testDialog_stillVisible_afterOrientationChange() {
        launchActivityIfNeeded()

        every { mockWebViewFactory.create(any()) } returns iamWebView

        val bundle = Bundle()
        bundle.putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
        bundle.putString(IamDialog.SID, SID)
        bundle.putString(IamDialog.URL, URL)
        bundle.putString(IamDialog.REQUEST_ID, REQUEST_ID_KEY)
        bundle.putSerializable("loading_time", InAppLoadingTime(0, 0))

        val fragmentScenario = launchFragment(bundle, initialState = Lifecycle.State.CREATED) {
            iamDialog
        }

        fragmentScenario.onFragment {
            fragmentScenario.moveToState(Lifecycle.State.STARTED)
            fragmentScenario.moveToState(Lifecycle.State.RESUMED)

            it.activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE

            it.activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

            val windowWidth = it.activity!!.window.decorView.measuredWidth
            val windowHeight = it.activity!!.window.decorView.measuredHeight

            val dialogWidth = it.view!!.layoutParams.width
            val dialogHeight = it.view!!.layoutParams.height

            windowHeight shouldBeGreaterThan 0
            windowWidth shouldBeGreaterThan 0
            dialogHeight shouldBe -1
            dialogWidth shouldBe -1
        }
    }

    @Test
    fun testOnResume_callsActions_ifProvided() {
        val args = Bundle()
        args.putString(CAMPAIGN_ID_KEY, "123456789")
        val actions: List<OnDialogShownAction> =
            listOf(mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))

        iamDialog.apply {
            setActions(actions)
            arguments = args
        }

        iamDialog.onResume()

        for (action in actions) {
            verify { (action).execute("123456789", null, null) }
        }
    }

    @Test
    fun testOnResume_callsActions_onlyOnce() {
        val actions: List<OnDialogShownAction> =
            listOf(mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))

        val args = Bundle()
        args.putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
        args.putString(IamDialog.SID, SID)
        args.putString(IamDialog.URL, URL)

        iamDialog.apply {
            setActions(actions)
            arguments = args
        }
        iamDialog.onResume()
        iamDialog.onResume()

        iamDialog.loadInApp(
            "<html></html>",
            InAppMetaData("123456789", null, null),
            MessageLoadedListener {},
            mockk(relaxed = true)
        )

        for (action in actions) {
            verify(exactly = 1) { action.execute(any(), any(), any()) }
        }
    }

    @Test
    fun testOnScreenTime_savesDuration_betweenResumeAndPause() {
        every { mockTimestampProvider.provideTimestamp() } returns 100L andThen 250L
        val args = Bundle()
        args.putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
        args.putString(IamDialog.SID, SID)
        args.putString(IamDialog.URL, URL)

        iamDialog.arguments = args
        iamDialog.onResume()

        iamDialog.loadInApp(
            "<html></html>",
            InAppMetaData("123456789", null, null),
            MessageLoadedListener {},
            mockk(relaxed = true)
        )

        iamDialog.onPause()

        val onScreenTime = iamDialog.arguments?.getLong(ON_SCREEN_TIME_KEY) ?: -1

        iamDialog.arguments shouldNotBe null
        onScreenTime shouldBe 150
    }

    @Test
    fun testOnScreenTime_aggregatesDurations_betweenMultipleResumeAndPause() {
        every { mockTimestampProvider.provideTimestamp() } returnsMany listOf(
            100,
            250L,
            1000L,
            1003
        )

        val args = Bundle()
        args.putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
        args.putString(IamDialog.SID, SID)
        args.putString(IamDialog.URL, URL)
        iamDialog.arguments = args
        iamDialog.onResume()

        iamDialog.loadInApp(
            "<html></html>",
            InAppMetaData("123456789", null, null),
            {},
            mockk(relaxed = true)
        )

        iamDialog.onPause()
        iamDialog.arguments shouldNotBe null
        iamDialog.arguments!!.getLong(ON_SCREEN_TIME_KEY) shouldBe 150

        iamDialog.onResume()
        iamDialog.onPause()

        iamDialog.arguments shouldNotBe null
        iamDialog.arguments!!.getLong(ON_SCREEN_TIME_KEY) shouldBe 153

    }

    @Test
    fun testOnStart_shouldNotThrowTheSpecifiedChildAlreadyHasAParent_exception() {
        launchActivityIfNeeded()

        every { mockWebViewFactory.create(any()) } returns iamWebView

        var result: Exception? = null
        try {
            val fragmentScenario = launchFragment(initialState = Lifecycle.State.CREATED) {
                iamDialog
            }
            displayDialog(fragmentScenario)
            fragmentScenario.onFragment {
                it.activity?.runOnUiThread { it.onStart() }
            }
        } catch (exception: IllegalStateException) {
            result = exception
        }

        result shouldBe null
    }

    @Test
    fun testOnStart_shouldNotThrowTheSpecifiedWebViewAlreadyHasAParent_exception() {
        launchActivityIfNeeded()

        every { mockWebViewFactory.create(any()) } returns iamWebView

        var result: Exception? = null
        try {

            runOnMain {
                val webView = WebView(getTargetContext())
                LinearLayout(getTargetContext()).addView(webView)

                iamWebView.webView = webView
            }

            every { mockWebViewFactory.create(any()) } returns iamWebView

            val fragmentScenario = launchFragment(initialState = Lifecycle.State.CREATED) {
                iamDialog
            }
            displayDialog(fragmentScenario)
            fragmentScenario.onFragment {
                it.activity?.runOnUiThread { it.onStart() }
            }
        } catch (exception: IllegalStateException) {
            result = exception
        }
        result shouldBe null
    }

    @Test
    fun testLoadInApp_shouldNotTriggerWebViewLoad_beforeOnStart() {
        val html = "<html></html>"
        val inAppMetaData = InAppMetaData(CAMPAIGN_ID, null, null)
        val messageLoadedListener = MessageLoadedListener { }

        val mockIamWebView: IamWebView = mockk(relaxed = true)
        every { mockWebViewFactory.create(any()) } returns mockIamWebView

        val dialog = IamDialog(
            mobileEngage().timestampProvider,
            mockWebViewFactory
        )

        ReflectionTestUtils.setInstanceField(dialog, "iamWebView", mockIamWebView)

        dialog.loadInApp(html, inAppMetaData, messageLoadedListener, mockk(relaxed = true))

        verify(exactly = 0) { mockIamWebView.load(any(), any(), any()) }
    }

    @Test
    fun testOnStart_shouldTriggerWebViewLoad_withStagedHtmlAndListener() {
        val mockIamWebView: IamWebView = mockk(relaxed = true)

        val html = "<html></html>"
        val inAppMetaData = InAppMetaData(CAMPAIGN_ID, null, null)
        val messageLoadedListener = MessageLoadedListener { }

        ReflectionTestUtils.setInstanceField(iamDialog, "iamWebView", mockIamWebView)
        ReflectionTestUtils.setInstanceField(iamDialog, "html", html)
        ReflectionTestUtils.setInstanceField(iamDialog, "inAppMetaData", inAppMetaData)
        ReflectionTestUtils.setInstanceField(iamDialog, "pendingPageLoadedListener", messageLoadedListener)

        ReflectionTestUtils.invokeInstanceMethod<Any?>(iamDialog, "triggerWebViewLoadOnce")

        verify { mockIamWebView.load(html, inAppMetaData, messageLoadedListener) }
    }

    @Test
    fun testOnStart_shouldTriggerWebViewLoad_onlyOnce_acrossMultipleStartStop() {
        val mockIamWebView: IamWebView = mockk(relaxed = true)

        val html = "<html></html>"
        val inAppMetaData = InAppMetaData(CAMPAIGN_ID, null, null)
        val messageLoadedListener = MessageLoadedListener { }

        ReflectionTestUtils.setInstanceField(iamDialog, "iamWebView", mockIamWebView)
        ReflectionTestUtils.setInstanceField(iamDialog, "html", html)
        ReflectionTestUtils.setInstanceField(iamDialog, "inAppMetaData", inAppMetaData)
        ReflectionTestUtils.setInstanceField(iamDialog, "pendingPageLoadedListener", messageLoadedListener)

        ReflectionTestUtils.invokeInstanceMethod<Any?>(iamDialog, "triggerWebViewLoadOnce")
        ReflectionTestUtils.invokeInstanceMethod<Any?>(iamDialog, "triggerWebViewLoadOnce")
        ReflectionTestUtils.invokeInstanceMethod<Any?>(iamDialog, "triggerWebViewLoadOnce")

        verify(exactly = 1) { mockIamWebView.load(html, inAppMetaData, messageLoadedListener) }
    }

    @Test
    fun testTwoSequentialDialogs_bothTriggerWebViewLoad() {
        val firstWebView: IamWebView = mockk(relaxed = true)
        val secondWebView: IamWebView = mockk(relaxed = true)

        val firstHtml = "<html><body>first</body></html>"
        val secondHtml = "<html><body>second</body></html>"
        val firstMeta = InAppMetaData("campaign-1", null, null)
        val secondMeta = InAppMetaData("campaign-2", null, null)
        val firstListener = MessageLoadedListener { }
        val secondListener = MessageLoadedListener { }

        val firstDialog = IamDialog(mockTimestampProvider, mockWebViewFactory)
        ReflectionTestUtils.setInstanceField(firstDialog, "iamWebView", firstWebView)
        ReflectionTestUtils.setInstanceField(firstDialog, "html", firstHtml)
        ReflectionTestUtils.setInstanceField(firstDialog, "inAppMetaData", firstMeta)
        ReflectionTestUtils.setInstanceField(firstDialog, "pendingPageLoadedListener", firstListener)
        ReflectionTestUtils.invokeInstanceMethod<Any?>(firstDialog, "triggerWebViewLoadOnce")

        val secondDialog = IamDialog(mockTimestampProvider, mockWebViewFactory)
        ReflectionTestUtils.setInstanceField(secondDialog, "iamWebView", secondWebView)
        ReflectionTestUtils.setInstanceField(secondDialog, "html", secondHtml)
        ReflectionTestUtils.setInstanceField(secondDialog, "inAppMetaData", secondMeta)
        ReflectionTestUtils.setInstanceField(secondDialog, "pendingPageLoadedListener", secondListener)
        ReflectionTestUtils.invokeInstanceMethod<Any?>(secondDialog, "triggerWebViewLoadOnce")

        verify { firstWebView.load(firstHtml, firstMeta, firstListener) }
        verify { secondWebView.load(secondHtml, secondMeta, secondListener) }
    }

    @Test
    fun testSaveOnScreenTime_shouldLogInAppLogWithMetric() {
        every { mockTimestampProvider.provideTimestamp() } returns 100L
        val loadingTime = InAppLoadingTime(0L, 150L)

        val args = Bundle().apply {
            putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
            putSerializable(IamDialog.LOADING_TIME, loadingTime)
            putString(IamDialog.REQUEST_ID, REQUEST_ID_KEY)
        }

        iamDialog.arguments = args

        val expectedLog = InAppLog(
            loadingTime,
            OnScreenTime(
                100L,
                0,
                100L
            ),
            CAMPAIGN_ID,
            REQUEST_ID_KEY
        )

        try {
            iamDialog.dismiss()
        } catch (ignoredExceptionFromSuper: IllegalStateException) {
        }

        verify { Logger.metric(match { it.topic == expectedLog.topic && it.data == expectedLog.data }) }
    }

    @Test
    fun testSaveOnScreenTime_shouldLogAppEventLogWithError_whenArgIsNull() {
        every { mockTimestampProvider.provideTimestamp() } returns 100L

        iamDialog.arguments = null

        val expectedLog = AppEventLog(
            "reporting iamDialog",
            mapOf("error" to "iamDialog - arguments has been null")
        )

        try {
            iamDialog.dismiss()
        } catch (ignoredExceptionFromSuper: IllegalStateException) {
        }

        verify { Logger.error(match { it.topic == expectedLog.topic && it.data == expectedLog.data }) }
    }

    @Test
    fun testSaveOnScreenTime_shouldLogAppEventLogWithError_whenCampaignIdIsNull() {
        every { mockTimestampProvider.provideTimestamp() } returns 100L

        val args = Bundle().apply {
            putString(IamDialog.REQUEST_ID, REQUEST_ID_KEY)
        }

        iamDialog.arguments = args

        val expectedLog = AppEventLog(
            "reporting iamDialog",
            mapOf("error" to "iamDialog - campaignId is null")
        )

        try {
            iamDialog.dismiss()
        } catch (ignoredExceptionFromSuper: IllegalStateException) {
        }

        verify { Logger.error(match { it.topic == expectedLog.topic && it.data == expectedLog.data }) }
    }

    @Test
    fun testSaveOnScreenTime_shouldLogAppEventLogWithInfo_whenLoadingTimeIsNull() {
        every { mockTimestampProvider.provideTimestamp() } returns 100L

        val args = Bundle().apply {
            putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
            putString(IamDialog.REQUEST_ID, REQUEST_ID_KEY)
        }

        iamDialog.arguments = args

        val expectedLog = AppEventLog(
            "reporting iamDialog",
            mapOf(
                "message" to "iamDialog - loadingTime is null",
                "campaignId" to CAMPAIGN_ID
            )
        )

        try {
            iamDialog.dismiss()
        } catch (ignoredExceptionFromSuper: IllegalStateException) {
        }

        verify { Logger.debug(match { it.topic == expectedLog.topic && it.data == expectedLog.data }) }
    }

    @Test
    fun testDismiss_doesNotThrow_whenStateSaved() {
        every { mockWebViewFactory.create(any()) } answers {
            IamWebView(mockConcurrentHandlerHolder, mockJsBridgeFactory, mockJSCommandFactory, firstArg())
        }

        val activityScenario = ActivityScenario.launch(EmptyFragmentActivity::class.java)
        val latch = CountDownLatch(1)

        activityScenario.onActivity { activity ->
            val bundle = Bundle().apply {
                putString(IamDialog.CAMPAIGN_ID, CAMPAIGN_ID)
                putString(IamDialog.SID, SID)
                putString(IamDialog.URL, URL)
                putString(IamDialog.REQUEST_ID, REQUEST_ID_KEY)
                putSerializable(IamDialog.LOADING_TIME, InAppLoadingTime(0, 0))
            }
            iamDialog.arguments = bundle
            runOnMain { iamDialog.showNow(activity.supportFragmentManager, IamDialog.TAG) }
            latch.countDown()
        }
        latch.await()

        activityScenario.moveToState(Lifecycle.State.CREATED)

        var caughtException: Exception? = null
        try {
            runOnMain { iamDialog.dismiss() }
        } catch (e: IllegalStateException) {
            caughtException = e
        }

        activityScenario.moveToState(Lifecycle.State.RESUMED)
        activityScenario.close()
        caughtException shouldBe null
    }

    private fun createWebView(): IamWebView {
        val webView = runOnMain {
            IamWebView(
                mockConcurrentHandlerHolder,
                mockJsBridgeFactory,
                mockJSCommandFactory,
                mockCurrentActivityProvider.get()
            )
        }
        return webView
    }

    private fun displayDialog(fragmentScenario: FragmentScenario<IamDialog>) {
        fragmentScenario.onFragment { dialog ->
            dialog.activity?.supportFragmentManager?.executePendingTransactions()
        }
        fragmentScenario.moveToState(Lifecycle.State.RESUMED)
    }
}