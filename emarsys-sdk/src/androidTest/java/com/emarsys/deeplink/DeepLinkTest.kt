package com.emarsys.deeplink


import android.app.Activity
import android.content.Intent
import com.emarsys.core.api.result.CompletionListener
import com.emarsys.di.FakeDependencyContainer
import com.emarsys.di.setupEmarsysComponent
import com.emarsys.mobileengage.deeplink.DeepLinkInternal
import com.emarsys.testUtil.ExtensionTestUtils.runOnMain
import com.emarsys.testUtil.IntegrationTestUtils
import io.mockk.mockk
import org.junit.After
import org.junit.Before
import org.junit.Test

class DeepLinkTest  {
    private lateinit var mockActivity: Activity
    private lateinit var mockCompletionListener: CompletionListener
    private lateinit var mockDeepLinkInternal: DeepLinkInternal
    private lateinit var deeplinkApi: DeepLink

    @Before
    fun setUp() {
        mockActivity = runOnMain { Activity() }
        mockCompletionListener = mockk(relaxed = true)
        mockDeepLinkInternal = org.mockito.kotlin.mock()
        deeplinkApi = DeepLink()

        setupEmarsysComponent(FakeDependencyContainer(
                deepLinkInternal = mockDeepLinkInternal))
    }

    @After
    fun tearDown() {
        IntegrationTestUtils.tearDownEmarsys()
    }

    @Test
    fun testDeepLinkApi_delegatesToInternal() {
        val intent = Intent()
        deeplinkApi.trackDeepLinkOpen(mockActivity, intent, mockCompletionListener)
        org.mockito.kotlin.verify(mockDeepLinkInternal).trackDeepLinkOpen(mockActivity, intent, mockCompletionListener)
    }
}