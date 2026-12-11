package com.emarsys.mobileengage.iam

import android.app.Activity
import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.testUtil.ExtensionTestUtils.runOnMain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Before
import org.junit.Test

class PushToInAppActionTest  {

    companion object {
        const val CAMPAIGN_ID = "campaignId"
        const val HTML = "html"
        const val SID = "sid"
        const val URL = "google.com"
        const val PRIORITY = 150
        const val TIMESTAMP: Long = 255555

    }

    private lateinit var pushToInAppAction: PushToInAppAction
    private lateinit var mockOverlayInAppPresenter: OverlayInAppPresenter
    private lateinit var mockTimestampProvider: TimestampProvider


    @Before
    fun setup() {
        mockOverlayInAppPresenter = mockk(relaxed = true)
        mockTimestampProvider = mockk(relaxed = true)

        pushToInAppAction = PushToInAppAction(
            mockOverlayInAppPresenter, CAMPAIGN_ID, HTML, SID, URL, mockTimestampProvider,
            PRIORITY
        )
    }

    @Test
    fun testExecute_runsWithCorrectParams() {
        every { mockTimestampProvider.provideTimestamp() } returns TIMESTAMP
        pushToInAppAction.execute(runOnMain { Activity() })

        verify {
            mockOverlayInAppPresenter.present(
                CAMPAIGN_ID,
                SID,
                URL,
                null,
                TIMESTAMP,
                HTML,
                null
            )
        }
    }

}