package com.emarsys.mobileengage.iam

import android.app.Activity
import com.emarsys.core.activity.TransitionSafeCurrentActivityWatchdog
import com.emarsys.core.handler.SdkHandler
import com.emarsys.core.provider.Property

internal class TestCurrentActivityWatchdog(handler: SdkHandler) : TransitionSafeCurrentActivityWatchdog(
    handler,
    object : Property<Activity?> {
        override fun get(): Activity? = null
        override fun set(value: Activity?) = Unit
    }
) {
    @Volatile
    var currentActivity: Activity? = null

    override fun activity(): Activity = checkNotNull(currentActivity)
}
