package com.emarsys.mobileengage.deeplink

import android.app.Activity
import android.content.Intent
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.mobileengage.di.setupMobileEngageComponent
import com.emarsys.mobileengage.di.tearDownMobileEngageComponent
import com.emarsys.mobileengage.fake.FakeMobileEngageDependencyContainer
import com.emarsys.mobileengage.iam.shutdownTestHandlers
import com.emarsys.mobileengage.util.waitForTask
import com.emarsys.testUtil.ExtensionTestUtils.runOnMain
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test

private class TestDeepLinkActivity(private val intents: List<Intent?>) : Activity() {
    private var index = 0

    override fun getIntent(): Intent? = intents[index.coerceAtMost(intents.lastIndex)].also { index++ }
}

class DeepLinkActionTest  {
    private lateinit var handlers: ConcurrentHandlerHolder
    private lateinit var mockDeepLinkInternal: DeepLinkInternal
    private lateinit var action: DeepLinkAction

    @Before
    fun setUp() {

        handlers = ConcurrentHandlerHolderFactory.create()
        setupMobileEngageComponent(FakeMobileEngageDependencyContainer(concurrentHandlerHolder = handlers))

        mockDeepLinkInternal = mockk(relaxed = true)
        action = DeepLinkAction(mockDeepLinkInternal)
    }

    @After
    fun tearDown() {
        try {
            shutdownTestHandlers(handlers)
        } finally {
            tearDownMobileEngageComponent()
        }
    }

    @Test
    fun testExecute_callsMobileEngageInternal() {
        val intent = Intent()
        val activity = runOnMain { TestDeepLinkActivity(listOf(intent)) }

        action.execute(activity)

        verify(timeout = 5000) { mockDeepLinkInternal.trackDeepLinkOpen(activity, intent, null) }
    }

    @Test
    fun testExecute_neverCallsMobileEngageInternal_whenIntentFromActivityIsNull() {
        val activity = runOnMain { TestDeepLinkActivity(listOf(null)) }

        action.execute(activity)
        waitForTask()

        verify(exactly = 0) {
            (mockDeepLinkInternal.trackDeepLinkOpen(
                eq(activity),
                any(),
                any()
            ))
        }
    }

    @Test
    fun testExecute_neverCallsMobileEngageInternal_whenActivityIsNull() {
        action.execute(null)
        waitForTask()

        verify(exactly = 0) { (mockDeepLinkInternal.trackDeepLinkOpen(any(), any(), any())) }
    }

    @Test
    fun testExecute_doesNotThrow_whenIntentBecomesNull_betweenCheckAndUse() {
        val intent = Intent()
        val activity = runOnMain { TestDeepLinkActivity(listOf(intent, null)) }

        action.execute(activity)
        waitForTask()
    }
}