package com.emarsys.inapp.ui

import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import com.emarsys.core.CoreCompletionHandler
import com.emarsys.core.api.result.CompletionListener
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.request.RequestManager
import com.emarsys.core.request.model.RequestModel
import com.emarsys.core.response.ResponseModel
import com.emarsys.di.FakeDependencyContainer
import com.emarsys.di.isEmarsysComponentSetup
import com.emarsys.di.setupEmarsysComponent
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridge
import com.emarsys.mobileengage.iam.jsbridge.IamJsBridgeFactory
import com.emarsys.mobileengage.iam.jsbridge.JSCommandFactory
import com.emarsys.mobileengage.iam.webview.IamWebView
import com.emarsys.mobileengage.iam.webview.IamWebViewFactory
import com.emarsys.mobileengage.request.MobileEngageRequestModelFactory
import com.emarsys.testUtil.ExtensionTestUtils.runOnMain
import com.emarsys.testUtil.IntegrationTestUtils
import com.emarsys.testUtil.fake.FakeActivity
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

class InlineInAppViewContentHeightTest {
    private companion object {
        const val VIEW_ID = "testViewId"
        const val TIMEOUT_MS = 5000L
        const val MEASURE_CONTENT_JS =
            "document.body.getBoundingClientRect().bottom * window.devicePixelRatio"

        fun html(boxHeightCss: String) =
            """<!DOCTYPE html><html><body style="margin:0">
               <div style="box-sizing:border-box;height:${boxHeightCss}px;border:1px solid red;border-radius:8px">Hello</div>
               </body></html>"""
    }

    private lateinit var concurrentHandlerHolder: ConcurrentHandlerHolder
    private lateinit var requestManager: RequestManager
    private lateinit var responseModel: ResponseModel
    private lateinit var iamWebView: IamWebView
    private lateinit var scenario: ActivityScenario<FakeActivity>

    @Before
    fun setUp() {
        concurrentHandlerHolder = ConcurrentHandlerHolderFactory.create()
        val jsBridge = mockk<IamJsBridge>(relaxed = true)
        val jsBridgeFactory = mockk<IamJsBridgeFactory>(relaxed = true) { every { createJsBridge(any()) } returns jsBridge }
        val jsCommandFactory = mockk<JSCommandFactory>(relaxed = true)
        val requestModel = mockk<RequestModel>(relaxed = true) { every { id } returns "requestId" }
        responseModel = mockk(relaxed = true) { every { this@mockk.requestModel } returns requestModel }
        requestManager = mockk(relaxed = true)
        scenario = ActivityScenario.launch(FakeActivity::class.java)
        scenario.onActivity { activity ->
            iamWebView = IamWebView(concurrentHandlerHolder, jsBridgeFactory, jsCommandFactory, activity)
            val webViewFactory = mockk<IamWebViewFactory>(relaxed = true) { every { create(any()) } returns iamWebView }
            val requestModelFactory = mockk<MobileEngageRequestModelFactory>(relaxed = true) {
                every { createFetchInlineInAppMessagesRequest(VIEW_ID) } returns requestModel
            }
            setupEmarsysComponent(
                FakeDependencyContainer(
                    webViewFactory = webViewFactory,
                    concurrentHandlerHolder = concurrentHandlerHolder,
                    requestManager = requestManager,
                    mobileEngageRequestModelFactory = requestModelFactory,
                )
            )
        }
    }

    @After
    fun tearDown() {
        if (isEmarsysComponentSetup()) IntegrationTestUtils.tearDownEmarsys()
        scenario.close()
    }

    @Test
    fun webViewHeight_shouldFitFractionalContentHeight() {
        val inlineInAppView = attachInlineInAppView()

        loadInApp(inlineInAppView, html("116.29"))

        val expected = expectedContentHeightPx()
        awaitWebViewHeight(expected) shouldBe expected
    }

    @Test
    fun webViewHeight_shouldFitContentHeight_whenContentHeightIsWholeCssPixels() {
        val inlineInAppView = attachInlineInAppView()

        loadInApp(inlineInAppView, html("116"))

        val expected = expectedContentHeightPx()
        awaitWebViewHeight(expected) shouldBe expected
    }

    @Test
    fun webViewHeight_shouldFollowContent_whenANewMessageIsLoaded() {
        val inlineInAppView = attachInlineInAppView()
        loadInApp(inlineInAppView, html("216.29"))
        awaitWebViewHeight(expectedContentHeightPx())

        loadInApp(inlineInAppView, html("116.29"))

        val expected = expectedContentHeightPx()
        awaitWebViewHeight(expected) shouldBe expected
    }

    @Test
    fun webViewHeight_shouldNotBeChanged_whenHeightIsOverridden() {
        val overriddenHeight = 123
        val inlineInAppView = attachInlineInAppView(overriddenHeight)

        loadInApp(inlineInAppView, html("116.29"))

        awaitWebViewHeight(overriddenHeight) shouldBe overriddenHeight
        runOnMain { iamWebView.webView.layoutParams.height } shouldBe overriddenHeight
    }

    private fun attachInlineInAppView(overrideHeight: Int? = null): InlineInAppView {
        lateinit var view: InlineInAppView
        scenario.onActivity { activity ->
            view = InlineInAppView(activity, null, overrideHeight)
            activity.setContentView(FrameLayout(activity).apply {
                addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            })
        }
        return view
    }

    private fun loadInApp(view: InlineInAppView, html: String) {
        val body = JSONObject().put(
            "inlineMessages",
            JSONArray().put(JSONObject().put("campaignId", "1").put("html", html).put("viewId", VIEW_ID))
        )
        every { requestManager.submitNow(any(), any()) } answers {
            every { responseModel.parsedBody } returns body
            (it.invocation.args[1] as CoreCompletionHandler).onSuccess("requestId", responseModel)
        }
        val latch = CountDownLatch(1)
        runOnMain {
            view.onCompletionListener = CompletionListener { latch.countDown() }
            view.loadInApp(VIEW_ID)
        }
        latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) shouldBe true
    }

    private fun expectedContentHeightPx(): Int {
        val latch = CountDownLatch(1)
        var result: String? = null
        runOnMain {
            iamWebView.webView.evaluateJavascript(MEASURE_CONTENT_JS) {
                result = it
                latch.countDown()
            }
        }
        latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) shouldBe true
        // The WebView renders its content snapped to device pixels.
        return result!!.toDouble().roundToInt()
    }

    private fun awaitWebViewHeight(expected: Int): Int {
        val webView: WebView = iamWebView.webView
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        var height = runOnMain { webView.height }
        while (height != expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
            height = runOnMain { webView.height }
        }
        return height
    }
}
