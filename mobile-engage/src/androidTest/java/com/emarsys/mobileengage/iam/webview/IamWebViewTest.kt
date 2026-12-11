package com.emarsys.mobileengage.iam.webview


import androidx.test.core.app.ActivityScenario
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridge
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridgeFactory
import com.emarsys.mobileengage.iam.jsbridge.JSCommandFactory
import com.emarsys.mobileengage.iam.jsbridge.OnAppEventListener
import com.emarsys.mobileengage.iam.jsbridge.OnCloseListener
import com.emarsys.mobileengage.iam.model.InAppMetaData
import com.emarsys.mobileengage.iam.shutdownTestHandlers
import com.emarsys.testUtil.ExtensionTestUtils.runOnMain
import com.emarsys.testUtil.fake.FakeActivity
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test

class IamWebViewTest  {

    private lateinit var iamWebView: IamWebView
    private lateinit var concurrentHandlerHolder: ConcurrentHandlerHolder
    private lateinit var mockJSBridgeFactory: IamJsBridgeFactory
    private lateinit var mockCommandFactory: JSCommandFactory
    private lateinit var mockJsBridge: IamJsBridge
    private lateinit var scenario: ActivityScenario<FakeActivity>

    @Before
    fun setUp() {
        concurrentHandlerHolder = ConcurrentHandlerHolderFactory.create()
        mockJsBridge = mockk(relaxed = true)
        val inAppMetaData = InAppMetaData("campaignId", "sid", "url")

        mockCommandFactory = mockk(relaxed = true)
            every { mockCommandFactory.inAppMetaData } returns inAppMetaData

        mockJSBridgeFactory = mockk(relaxed = true)
            every { mockJSBridgeFactory.createJsBridge(mockCommandFactory) } returns mockJsBridge

        scenario = ActivityScenario.launch(FakeActivity::class.java)
        scenario.onActivity { activity ->
            iamWebView = IamWebView(
                concurrentHandlerHolder,
                mockJSBridgeFactory,
                mockCommandFactory,
                activity
            )
        }
    }

    @After
    fun tearDown() {
        try {
            if (::scenario.isInitialized && ::iamWebView.isInitialized) {
                scenario.onActivity { iamWebView.purge() }
            }
        } finally {
            try {
                if (::scenario.isInitialized) scenario.close()
            } finally {
                if (::concurrentHandlerHolder.isInitialized) shutdownTestHandlers(concurrentHandlerHolder)
            }
        }
    }

    @Test
    fun testInit_shouldSetWebView() {
        iamWebView.webView shouldNotBe null
        val jsEnabled = runOnMain {
            iamWebView.webView.settings.javaScriptEnabled
        }
        jsEnabled shouldBe true
    }

    @Test
    fun testLoad_shouldSetInAppMetaData_onCommandFactory() {
        val html = "<html>Hello World</html>"
        val campaignId = "test Id"
        val sid = "test sid"
        val url = "test url"
        val metaData = InAppMetaData(campaignId, sid, url)
        val messageLoadedListener: MessageLoadedListener = mockk(relaxed = true)

        runOnMain {
            iamWebView.load(html, metaData, messageLoadedListener)
        }

        verify(timeout = 5000) { mockCommandFactory.inAppMetaData = metaData }
    }

    @Test
    fun testOnCloseTriggered() {
        val onCloseListener: OnCloseListener = mockk(relaxed = true)

        iamWebView.onCloseTriggered = onCloseListener

        verify(timeout = 5000) { mockCommandFactory.onCloseTriggered = onCloseListener }
    }

    @Test
    fun testOnAppEventTriggered() {
        val onAppEventTriggered: OnAppEventListener = mockk(relaxed = true)

        iamWebView.onAppEventTriggered = onAppEventTriggered

        verify(timeout = 5000) { mockCommandFactory.onAppEventTriggered = onAppEventTriggered }
    }

}