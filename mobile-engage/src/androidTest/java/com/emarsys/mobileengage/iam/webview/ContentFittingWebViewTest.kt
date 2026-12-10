package com.emarsys.mobileengage.iam.webview

import android.content.Context
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import com.emarsys.testUtil.ExtensionTestUtils.runOnMain
import com.emarsys.testUtil.fake.FakeActivity
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

class ContentFittingWebViewTest {

    private companion object {
        const val TIMEOUT_MS = 5000L
        const val CONTENT_BOTTOM_PX_JS =
            "document.body.getBoundingClientRect().bottom * window.devicePixelRatio"

        fun html(boxHeightCss: String) =
            """<!DOCTYPE html><html><body style="margin:0">
               <div id="box" style="box-sizing:border-box;height:${boxHeightCss}px;border:1px solid red"></div>
               </body></html>"""
    }

    private lateinit var scenario: ActivityScenario<FakeActivity>
    private lateinit var webView: ContentFittingWebView

    @Before
    fun setUp() {
        scenario = ActivityScenario.launch(FakeActivity::class.java)
    }

    @After
    fun tearDown() {
        try {
            if (::webView.isInitialized) {
                runOnMain {
                    (webView.parent as? ViewGroup)?.removeView(webView)
                    webView.destroy()
                }
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun height_shouldFitFractionalContent_whenHeightIsWrapContent() {
        attach(WRAP_CONTENT)

        load(html("116.29"))

        val expected = renderedContentHeightPx()
        awaitHeight(expected) shouldBe expected
        // The scroll range catches up with a resize one frame later.
        awaitScrollRange(expected) shouldBe expected
    }

    @Test
    fun height_shouldFollowContent_whenContentGrowsAfterLoad() {
        attach(WRAP_CONTENT)
        load(html("116.29"))
        awaitHeight(renderedContentHeightPx())

        evaluate("document.getElementById('box').style.height = '200.29px'")

        val expected = renderedContentHeightPx()
        awaitHeight(expected) shouldBe expected
    }

    @Test
    fun height_shouldFollowContent_whenContentShrinks() {
        attach(WRAP_CONTENT)
        load(html("216.29"))
        awaitHeight(renderedContentHeightPx())

        load(html("116.29"))

        val expected = renderedContentHeightPx()
        awaitHeight(expected) shouldBe expected
    }

    @Test
    fun height_shouldNotReuseCorrection_whenNewContentHasSamePlatformHeight() {
        // On a 2.625 density device both pages get the same platform height (304px), but render
        // to 305px and 304px respectively.
        attach(WRAP_CONTENT)
        load(html("116.29"))
        awaitHeight(renderedContentHeightPx())

        load(html("115.9"))

        val expected = renderedContentHeightPx()
        awaitHeight(expected) shouldBe expected
    }

    @Test
    fun height_shouldNotBeChanged_whenHeightIsExact() {
        attach(123)

        load(html("116.29"))

        awaitHeight(123) shouldBe 123
    }

    @Test
    fun height_shouldRespectParentLimit() {
        val limit = 100
        attach(WRAP_CONTENT, parentHeight = limit)

        load(html("116.29"))

        awaitHeight(limit) shouldBe limit
        assertNoLayoutLoop()
    }

    @Test
    fun height_shouldRespectParentLimit_whenLimitIsWithinRoundingError() {
        attach(WRAP_CONTENT)
        load(html("116.29"))
        val limit = renderedContentHeightPx() - 1

        runOnMain {
            val parent = webView.parent as ViewGroup
            parent.layoutParams = parent.layoutParams.apply { height = limit }
        }

        awaitHeight(limit) shouldBe limit
        assertNoLayoutLoop()
    }

    @Test
    fun height_shouldFillParent_whenHeightIsMatchParent() {
        attach(MATCH_PARENT, parentHeight = 500)

        load(html("116.29"))

        awaitHeight(500) shouldBe 500
        assertNoLayoutLoop()
    }

    @Test
    fun height_shouldFitContentWithoutLayoutLoop_whenParentMeasuresTwiceWithDifferentSpecs() {
        attach(WRAP_CONTENT, parentFactory = { TwoPassMeasuringLayout(it) })

        load(html("116.29"))

        val expected = renderedContentHeightPx()
        awaitHeight(expected) shouldBe expected
        assertNoLayoutLoop()
    }

    private class TwoPassMeasuringLayout(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val child = getChildAt(0) ?: return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            child.measure(
                MeasureSpec.makeMeasureSpec(width / 2, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            )
            child.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            )
            setMeasuredDimension(width, child.measuredHeight)
        }
    }

    private fun attach(
        height: Int,
        parentHeight: Int = WRAP_CONTENT,
        parentFactory: (Context) -> ViewGroup = { LinearLayout(it) }
    ) {
        scenario.onActivity { activity ->
            webView = ContentFittingWebView(activity)
            webView.settings.javaScriptEnabled = true
            val parent = parentFactory(activity).apply {
                addView(webView, ViewGroup.LayoutParams(MATCH_PARENT, height))
            }
            activity.setContentView(FrameLayout(activity).apply {
                addView(parent, ViewGroup.LayoutParams(MATCH_PARENT, parentHeight))
            })
        }
    }

    private fun load(html: String) {
        val pageFinished = CountDownLatch(1)
        runOnMain {
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) = pageFinished.countDown()
            }
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }
        pageFinished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) shouldBe true
    }

    private fun assertNoLayoutLoop() {
        Thread.sleep(500)
        runOnMain { webView.isLayoutRequested } shouldBe false
    }

    private fun evaluate(script: String): String? {
        val latch = CountDownLatch(1)
        var result: String? = null
        runOnMain {
            webView.evaluateJavascript(script) {
                result = it
                latch.countDown()
            }
        }
        latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) shouldBe true
        return result
    }

    // The WebView renders its content snapped to device pixels.
    private fun renderedContentHeightPx(): Int = evaluate(CONTENT_BOTTOM_PX_JS)!!.toDouble().roundToInt()

    private fun scrollRange(): Int =
        View::class.java.getDeclaredMethod("computeVerticalScrollRange")
            .apply { isAccessible = true }
            .invoke(webView) as Int

    private fun awaitHeight(expected: Int): Int = awaitValue(expected) { webView.height }

    private fun awaitScrollRange(expected: Int): Int = awaitValue(expected) { scrollRange() }

    private fun awaitValue(expected: Int, read: () -> Int): Int {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        var value = runOnMain(read)
        while (value != expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
            value = runOnMain(read)
        }
        return value
    }
}
