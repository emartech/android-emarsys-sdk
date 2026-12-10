package com.emarsys.mobileengage.iam.webview

import android.content.Context
import android.graphics.Canvas
import android.view.ViewGroup
import android.webkit.WebView
import kotlin.math.ceil

/**
 * With `WRAP_CONTENT` height the platform WebView measures itself as
 * `floor(round(contentHeightCss) * density)`, which on fractional densities can be a few pixels
 * shorter than the rendered content. The overflow, read from the vertical scroll range, is added
 * once on top of the platform measurement it belongs to, capped to the maximum rounding error.
 */
internal class ContentFittingWebView(context: Context) : WebView(context) {

    private var platformWidth = 0
    private var platformHeight = 0
    private var correctedWidth = 0
    private var correctedHeight = 0
    private var overflowPx = 0

    private val requestLayoutRunnable = Runnable { requestLayout() }

    override fun loadDataWithBaseURL(
        baseUrl: String?,
        data: String,
        mimeType: String?,
        encoding: String?,
        historyUrl: String?
    ) {
        if (overflowPx > 0) {
            correctedWidth = 0
            correctedHeight = 0
            overflowPx = 0
            requestLayout()
        }
        super.loadDataWithBaseURL(baseUrl, data, mimeType, encoding, historyUrl)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) return

        platformWidth = measuredWidth
        platformHeight = measuredHeight
        if (isPlatformSizeCorrected()) {
            setMeasuredDimension(
                measuredWidthAndState,
                resolveSizeAndState(platformHeight + overflowPx, heightMeasureSpec, 0)
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (layoutParams?.height != ViewGroup.LayoutParams.WRAP_CONTENT || isLayoutRequested) return
        // Right after a resize the scroll range lags one frame behind, so measure only once.
        if (platformHeight == 0 || isPlatformSizeCorrected() || height != platformHeight) return

        val overflow = computeVerticalScrollRange() - height
        if (overflow in 1..maxRoundingErrorPx()) {
            correctedWidth = platformWidth
            correctedHeight = platformHeight
            overflowPx = overflow
            removeCallbacks(requestLayoutRunnable)
            post(requestLayoutRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(requestLayoutRunnable)
        super.onDetachedFromWindow()
    }

    private fun isPlatformSizeCorrected() = overflowPx > 0 &&
        platformWidth == correctedWidth && platformHeight == correctedHeight

    private fun maxRoundingErrorPx() = ceil(resources.displayMetrics.density).toInt() + 1
}
