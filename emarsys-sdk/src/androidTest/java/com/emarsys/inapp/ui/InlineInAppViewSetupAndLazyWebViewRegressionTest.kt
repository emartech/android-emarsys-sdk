package com.emarsys.inapp.ui

import android.view.LayoutInflater
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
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
import com.emarsys.di.tearDownEmarsysComponent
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
import io.kotest.matchers.types.shouldBeTypeOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.whenever
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class InlineInAppViewSetupAndLazyWebViewRegressionTest {
    private companion object {
        const val VIEW_ID = "testViewId"
        const val REQUEST_ID = "testRequestId"
    }

    private lateinit var concurrentHandlerHolder: ConcurrentHandlerHolder
    private lateinit var mockWebViewFactory: IamWebViewFactory
    private lateinit var mockIamWebView: IamWebView
    private lateinit var mockRequestManager: RequestManager
    private lateinit var mockRequestModelFactory: MobileEngageRequestModelFactory
    private lateinit var mockRequestModel: RequestModel
    private lateinit var mockResponseModel: ResponseModel
    private lateinit var scenario: ActivityScenario<FakeActivity>
    private lateinit var component: FakeDependencyContainer

    @Before
    fun setUp() {
        concurrentHandlerHolder = ConcurrentHandlerHolderFactory.create()
        val jsBridge = mockk<IamJsBridge>(relaxed = true)
        val jsBridgeFactory = mockk<IamJsBridgeFactory>(relaxed = true) { every { createJsBridge(any()) } returns jsBridge }
        val jsCommandFactory = mockk<JSCommandFactory>(relaxed = true)
        scenario = ActivityScenario.launch(FakeActivity::class.java)
        scenario.onActivity { activity ->
            mockIamWebView = spyk(runOnMain {
                IamWebView(concurrentHandlerHolder, jsBridgeFactory, jsCommandFactory, activity)
            })
            mockWebViewFactory = org.mockito.kotlin.mock()
            whenever(mockWebViewFactory.create(org.mockito.kotlin.any())).thenReturn(mockIamWebView)
            mockRequestModel = mockk(relaxed = true) { every { id } returns REQUEST_ID }
            mockResponseModel = mockk(relaxed = true) { every { requestModel } returns mockRequestModel }
            mockRequestManager = mockk(relaxed = true)
            mockRequestModelFactory = mockk(relaxed = true) {
                every { createFetchInlineInAppMessagesRequest(VIEW_ID) } returns mockRequestModel
            }
            component = FakeDependencyContainer(
                webViewFactory = mockWebViewFactory,
                concurrentHandlerHolder = concurrentHandlerHolder,
                requestManager = mockRequestManager,
                mobileEngageRequestModelFactory = mockRequestModelFactory,
            )
            setupEmarsysComponent(component)
        }
        runOnMain {}
    }

    @After
    fun tearDown() {
        if (isEmarsysComponentSetup()) IntegrationTestUtils.tearDownEmarsys()
        scenario.close()
    }

    @Test
    fun constructorBeforeSdkSetup_mustNotThrow() {
        tearDownEmarsysComponent()
        val failure = AtomicReference<Throwable?>()

        scenario.onActivity { activity ->
            try {
                InlineInAppView(activity)
            } catch (error: Throwable) {
                failure.set(error)
            }
        }

        failure.get() shouldBe null
    }

    @Test
    fun constructor_mustNotCreateWebView() {
        scenario.onActivity { activity ->
            InlineInAppView(activity)
        }
        runOnMain {}

        org.mockito.kotlin.verify(mockWebViewFactory, org.mockito.kotlin.never()).create(org.mockito.kotlin.any())
    }

    @Test
    fun loadInAppBeforeSdkSetup_reportsErrorInsteadOfCrashing() {
        lateinit var view: InlineInAppView
        scenario.onActivity { activity -> view = InlineInAppView(activity) }
        tearDownEmarsysComponent()
        val error = AtomicReference<Throwable?>()
        val completed = CountDownLatch(1)
        view.onCompletionListener = CompletionListener {
            error.set(it)
            completed.countDown()
        }

        scenario.onActivity { view.loadInApp(VIEW_ID) }

        completed.await(2, TimeUnit.SECONDS) shouldBe true
        error.get().shouldBeTypeOf<IllegalStateException>()
    }

    @Test
    fun loadInApp_createsWebViewOnlyWhenContentArrives() {
        respondWith(JSONObject("""{"inlineMessages":[{"campaignId":"765","html":"<html>Hello</html>","viewId":"$VIEW_ID"}]}"""))
        lateinit var view: InlineInAppView
        scenario.onActivity { activity -> view = InlineInAppView(activity) }
        org.mockito.kotlin.verify(mockWebViewFactory, org.mockito.kotlin.never()).create(org.mockito.kotlin.any())
        val completed = CountDownLatch(1)
        view.onCompletionListener = CompletionListener { completed.countDown() }

        view.loadInApp(VIEW_ID)

        completed.await(5, TimeUnit.SECONDS) shouldBe true
        org.mockito.kotlin.verify(mockWebViewFactory).create(org.mockito.kotlin.any())
    }

    @Test
    fun loadInApp_withoutContent_mustNotCreateWebView() {
        respondWith(JSONObject("""{"inlineMessages":[]}"""))
        lateinit var view: InlineInAppView
        scenario.onActivity { activity -> view = InlineInAppView(activity) }
        val completed = CountDownLatch(1)
        view.onCompletionListener = CompletionListener { completed.countDown() }

        view.loadInApp(VIEW_ID)

        completed.await(5, TimeUnit.SECONDS) shouldBe true
        runOnMain {}
        org.mockito.kotlin.verify(mockWebViewFactory, org.mockito.kotlin.never()).create(org.mockito.kotlin.any())
    }

    @Test
    fun xmlViewId_loadsWhenAttached_withoutCreatingWebViewDuringInflation() {
        val submitted = CountDownLatch(1)
        every { mockRequestManager.submitNow(any(), any()) } answers { submitted.countDown() }

        scenario.onActivity { activity ->
            val parser = InstrumentationRegistry.getInstrumentation().context.resources
                .getLayout(com.emarsys.test.R.layout.regression_inline_in_app)
            try {
                val view = LayoutInflater.from(activity).inflate(parser, null) as InlineInAppView
                org.mockito.kotlin.verify(mockWebViewFactory, org.mockito.kotlin.never()).create(org.mockito.kotlin.any())
                activity.setContentView(view)
            } finally {
                parser.close()
            }
        }

        submitted.await(5, TimeUnit.SECONDS) shouldBe true
        verify { mockRequestModelFactory.createFetchInlineInAppMessagesRequest(VIEW_ID) }
    }

    private fun respondWith(body: JSONObject) {
        every { mockRequestManager.submitNow(any(), any()) } answers {
            val handler = it.invocation.args[1] as CoreCompletionHandler
            every { mockResponseModel.parsedBody } returns body
            handler.onSuccess(REQUEST_ID, mockResponseModel)
        }
    }
}
