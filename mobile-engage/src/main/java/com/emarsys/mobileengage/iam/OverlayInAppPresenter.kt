package com.emarsys.mobileengage.iam

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.emarsys.core.Mockable
import com.emarsys.core.activity.TransitionSafeCurrentActivityWatchdog
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.provider.activity.fragmentManager
import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.core.util.log.Logger
import com.emarsys.core.util.log.entry.CrashLog
import com.emarsys.core.util.log.entry.InAppLoadingTime
import com.emarsys.mobileengage.iam.dialog.IamDialog
import com.emarsys.mobileengage.iam.dialog.IamDialogProvider
import com.emarsys.mobileengage.iam.model.InAppMetaData
import com.emarsys.mobileengage.iam.webview.MessageLoadedListener
import java.util.concurrent.atomic.AtomicBoolean

@Mockable
class OverlayInAppPresenter(
    private val concurrentHandlerHolder: ConcurrentHandlerHolder,
    private val dialogProvider: IamDialogProvider,
    private val timestampProvider: TimestampProvider,
    private val currentActivityWatchdog: TransitionSafeCurrentActivityWatchdog
) {
    private var showingInProgress = false

    fun present(
        campaignId: String, sid: String?, url: String?, requestId: String?, startTimestamp: Long,
        html: String, messageLoadedListener: MessageLoadedListener?
    ) {
        val shownDialog =
            currentActivityWatchdog.activity().fragmentManager()?.findFragmentByTag(IamDialog.TAG)
        if (shownDialog == null && !showingInProgress) {
            showingInProgress = true
            concurrentHandlerHolder.postOnMain {
                val completed = AtomicBoolean(false)
                fun completeWithoutPageLoad() {
                    if (completed.compareAndSet(false, true)) handleError(messageLoadedListener)
                }
                try {
                    val iamDialog = dialogProvider.provideDialog(campaignId, sid, url, requestId)
                    val activity = currentActivityWatchdog.activity()

                    val onPageLoaded = MessageLoadedListener {
                        if (!completed.compareAndSet(false, true)) return@MessageLoadedListener
                        val endTimestamp = timestampProvider.provideTimestamp()
                        iamDialog.setInAppLoadingTime(
                            InAppLoadingTime(
                                startTimestamp,
                                endTimestamp
                            )
                        )
                        concurrentHandlerHolder.coreHandler.post {
                            messageLoadedListener?.onMessageLoaded()
                            showingInProgress = false
                        }
                    }

                    iamDialog.loadInApp(
                        html, InAppMetaData(campaignId, sid, url),
                        onPageLoaded,
                        activity
                    )

                    val fragmentManager = activity.fragmentManager()
                    if (fragmentManager != null && fragmentManager.findFragmentByTag(IamDialog.TAG) == null && !fragmentManager.isStateSaved) {
                        iamDialog.lifecycle.addObserver(object : DefaultLifecycleObserver {
                            override fun onDestroy(owner: LifecycleOwner) {
                                completeWithoutPageLoad()
                            }
                        })
                        iamDialog.show(fragmentManager, IamDialog.TAG)
                    } else {
                        completeWithoutPageLoad()
                    }
                } catch (e: Exception) {
                    Logger.error(CrashLog(e))
                    completeWithoutPageLoad()
                }
            }
        } else {
            messageLoadedListener?.onMessageLoaded()
        }
    }

    private fun handleError(messageLoadedListener: MessageLoadedListener?) {
        concurrentHandlerHolder.coreHandler.post {
            messageLoadedListener?.onMessageLoaded()
            showingInProgress = false
        }
    }
}
