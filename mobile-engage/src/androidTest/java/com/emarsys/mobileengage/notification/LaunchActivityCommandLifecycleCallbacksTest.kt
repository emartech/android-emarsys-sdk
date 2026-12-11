package com.emarsys.mobileengage.notification

import android.app.Activity
import androidx.test.platform.app.InstrumentationRegistry
import io.kotest.matchers.shouldBe
import org.junit.Test
import java.util.concurrent.CountDownLatch

class LaunchActivityCommandLifecycleCallbacksTest {
    @Test
    fun testOnResume_withCorrectActivity() {
        val latch = CountDownLatch(1)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            LaunchActivityCommandLifecycleCallbacks(latch).onActivityResumed(Activity())
        }

        latch.count shouldBe 0
    }
}
