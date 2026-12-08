package com.emarsys.inapp.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.emarsys.R
import com.emarsys.core.CoreCompletionHandler
import com.emarsys.core.api.ResponseErrorException
import com.emarsys.core.api.result.CompletionListener
import com.emarsys.core.response.ResponseModel
import com.emarsys.mobileengage.di.MobileEngageComponent
import com.emarsys.mobileengage.di.isMobileEngageComponentSetup
import com.emarsys.mobileengage.di.mobileEngage
import com.emarsys.mobileengage.iam.jsbridge.OnAppEventListener
import com.emarsys.mobileengage.iam.jsbridge.OnCloseListener
import com.emarsys.mobileengage.iam.model.InAppMetaData
import com.emarsys.mobileengage.iam.webview.IamWebView
import com.emarsys.mobileengage.iam.webview.IamWebViewCreationFailedException
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class InlineInAppView : LinearLayout {

    private var iamWebView: IamWebView? = null
    private var viewId: String? = null
    private var loadOnAttach = false

    var onCloseListener: OnCloseListener? = null
        set(value) {
            iamWebView?.onCloseTriggered = value
            field = value
        }
    var onAppEventListener: OnAppEventListener? = null
        set(value) {
            iamWebView?.onAppEventTriggered = value
            field = value
        }
    var onCompletionListener: CompletionListener? = null

    private var webViewHeightParam: Int = ViewGroup.LayoutParams.WRAP_CONTENT
    private var webViewWidthParam: Int = ViewGroup.LayoutParams.MATCH_PARENT

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        commonConstructor(attrs)
    }

    @JvmOverloads
    constructor(
        context: Context,
        overrideWebViewWidthParam: Int? = null,
        overrideWebViewHeightParam: Int? = null
    ) : super(
        context
    ) {
        webViewWidthParam = overrideWebViewWidthParam ?: webViewWidthParam
        webViewHeightParam = overrideWebViewHeightParam ?: webViewHeightParam
        commonConstructor()
    }

    private fun commonConstructor(attrs: AttributeSet? = null) {
        visibility = GONE
        val intArray = IntArray(1).apply { this[0] = R.attr.view_id }
        val attributes = context.obtainStyledAttributes(attrs, intArray)
        viewId = attributes.getString(0)
        attributes.recycle()
        loadOnAttach = viewId != null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (loadOnAttach) {
            viewId?.let { loadInApp(it) }
        }
    }

    private fun createWebView(component: MobileEngageComponent): IamWebView? {
        val webView = try {
            component.webViewFactory.create(context)
        } catch (e: IamWebViewCreationFailedException) {
            onCompletionListener?.onCompleted(IllegalArgumentException("WebView can not be created, please try again later!"))
            return null
        }
        webView.onAppEventTriggered = onAppEventListener
        webView.onCloseTriggered = onCloseListener
        setupViewHierarchy(webView)
        iamWebView = webView
        return webView
    }

    private fun setupViewHierarchy(iamWebView: IamWebView) {
        addView(iamWebView.webView)
        with(iamWebView.webView.layoutParams) {
            width = webViewWidthParam
            height = webViewHeightParam
        }
    }

    fun loadInApp(viewId: String) {
        if (!isMobileEngageComponentSetup()) {
            onCompletionListener?.onCompleted(IllegalStateException("Emarsys SDK has to be set up before loading an inline in-app message!"))
            return
        }
        loadOnAttach = false
        val component = mobileEngage()
        component.concurrentHandlerHolder.coreHandler.post {
            this.viewId = viewId
            fetchInlineInAppMessage(component, viewId) { html, campaignId ->
                component.concurrentHandlerHolder.postOnMain {
                    val webView = iamWebView ?: createWebView(component) ?: return@postOnMain
                    webView.load(html, InAppMetaData(campaignId, null, null)) {
                        visibility = View.VISIBLE
                        onCompletionListener?.onCompleted(null)
                    }
                }
            }
        }
    }

    private fun fetchInlineInAppMessage(
        component: MobileEngageComponent,
        viewId: String,
        callback: (html: String, campaignId: String) -> Unit
    ) {
        val requestModel = component.mobileEngageRequestModelFactory.createFetchInlineInAppMessagesRequest(viewId)
        component.requestManager.submitNow(requestModel, object : CoreCompletionHandler {
            override fun onSuccess(id: String, responseModel: ResponseModel) {
                val messageResponseModel = filterMessagesById(responseModel)
                val html = messageResponseModel?.optString("html")
                val campaignId = messageResponseModel?.optString("campaignId")
                if (!html.isNullOrEmpty() && !campaignId.isNullOrEmpty()) {
                    callback(html, campaignId)
                } else {
                    onCompletionListener?.onCompleted(IllegalArgumentException("Inline In-App HTML content must not be empty, please check your viewId!"))
                }
            }

            override fun onError(id: String, responseModel: ResponseModel) {
                onCompletionListener?.onCompleted(
                    ResponseErrorException(
                        responseModel.statusCode,
                        responseModel.message,
                        responseModel.body
                    )
                )
            }

            override fun onError(id: String, cause: Exception) {
                onCompletionListener?.onCompleted(cause)
            }
        })
    }

    private fun filterMessagesById(responseModel: ResponseModel): JSONObject? {
        val inlineMessages: JSONArray? = responseModel.parsedBody?.optJSONArray("inlineMessages")
        if (inlineMessages != null) {
            for (i in 0 until inlineMessages.length()) {
                if (inlineMessages.getJSONObject(i).optString("viewId")
                        .lowercase(Locale.ENGLISH) == viewId?.lowercase(Locale.ENGLISH)
                ) {
                    return inlineMessages.getJSONObject(i)
                }
            }
        }
        return null
    }

}