package com.emarsys.testUtil


import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import com.emarsys.Emarsys
import com.emarsys.di.emarsys
import com.emarsys.di.tearDownEmarsysComponent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

object IntegrationTestUtils {

    fun doLogin(
        contactFieldId: Int = 2575,
        contactFieldValue: String = "test@test.com",
        pushToken: String = "integration_test_push_token"
    ) {
        if (emarsys().clientStateStorage.get() == null) {
            requireSuccessfulCompletion("Track device info") { callback ->
                emarsys().clientServiceInternal.trackDeviceInfo { callback(it) }
            }
        }

        completeLogin(
            setPushToken = { callback -> Emarsys.push.setPushToken(pushToken) { callback(it) } },
            setContact = { callback -> Emarsys.setContact(contactFieldId, contactFieldValue) { callback(it) } }
        )
    }

    internal fun completeLogin(
        setPushToken: ((Throwable?) -> Unit) -> Unit,
        setContact: ((Throwable?) -> Unit) -> Unit,
        timeoutMillis: Long = 60_000
    ) {
        requireSuccessfulCompletion("Set push token", timeoutMillis, setPushToken)
        requireSuccessfulCompletion("Set contact", timeoutMillis, setContact)
    }

    internal fun <T> awaitResult(
        operation: String,
        timeoutMillis: Long = 60_000,
        submit: ((T) -> Unit) -> Unit
    ): T {
        val completed = AtomicBoolean(false)
        val duplicate = AtomicBoolean(false)
        val result = AtomicReference<T>()
        val latch = CountDownLatch(1)
        submit {
            if (completed.compareAndSet(false, true)) {
                result.set(it)
                latch.countDown()
            } else {
                duplicate.set(true)
            }
        }
        check(latch.await(timeoutMillis, TimeUnit.MILLISECONDS)) { "$operation timed out" }
        check(!duplicate.get()) { "$operation called its callback more than once" }
        return result.get()
    }

    private fun requireSuccessfulCompletion(
        operation: String,
        timeoutMillis: Long = 60_000,
        submit: ((Throwable?) -> Unit) -> Unit
    ) {
        val error = awaitResult(operation, timeoutMillis, submit)
        if (error != null) throw AssertionError("$operation failed", error)
    }

    internal fun runCleanupSteps(core: () -> Unit, main: () -> Unit) {
        var firstFailure: Throwable? = null
        try {
            core()
        } catch (error: Throwable) {
            firstFailure = error
        }
        try {
            main()
        } catch (error: Throwable) {
            val original = firstFailure
            if (original == null) firstFailure = error
            else if (original !== error) original.addSuppressed(error)
        }
        firstFailure?.let { throw it }
    }

    @Synchronized
    fun tearDownEmarsys(application: Application? = null, timeoutMillis: Long = 60_000) {
        val component = emarsys()
        val handlers = component.concurrentHandlerHolder
        try {
            runCleanupSteps(
                core = {
                    val coreFailure = awaitResult<Throwable?>("Core teardown", timeoutMillis) { callback ->
                        check(handlers.coreHandler.post {
                            val failure = try {
                                if (application != null) {
                                    application.unregisterActivityLifecycleCallbacks(component.activityLifecycleWatchdog)
                                    application.unregisterActivityLifecycleCallbacks(component.transitionSafeCurrentActivityWatchdog)
                                }

                                component.clientStateStorage.remove()
                                component.contactFieldValueStorage.remove()
                                component.contactTokenStorage.remove()
                                component.pushTokenStorage.remove()
                                component.refreshTokenStorage.remove()
                                component.deviceInfoPayloadStorage.remove()

                                component.clientServiceStorage.remove()
                                component.eventServiceStorage.remove()
                                component.deepLinkServiceStorage.remove()
                                component.messageInboxServiceStorage.remove()
                                component.predictServiceStorage.remove()
                                null
                            } catch (error: Throwable) {
                                error
                            }
                            callback(failure)
                        }) { "Core teardown was rejected" }
                        handlers.coreLooper.quitSafely()
                    }
                    if (coreFailure != null) throw AssertionError("Core teardown failed", coreFailure)
                },
                main = {
                    val mainFailure = awaitResult<Throwable?>("Main teardown", timeoutMillis) { callback ->
                        check(handlers.uiHandler.post {
                            val failure = try {
                                val lifecycle = ProcessLifecycleOwner.get().lifecycle
                                if (lifecycle is LifecycleRegistry) {
                                    repeat(lifecycle.observerCount) {
                                        val observerMap = ReflectionTestUtils.getInstanceField<Any>(lifecycle, "observerMap")
                                        val observer = observerMap
                                            ?.let { ReflectionTestUtils.getInstanceField<Any>(it, "head") }
                                            ?.let { ReflectionTestUtils.getInstanceField<LifecycleObserver>(it, "key") }
                                            ?: return@repeat
                                        ProcessLifecycleOwner.get().lifecycle.removeObserver(observer)
                                    }
                                }
                                null
                            } catch (error: Throwable) {
                                error
                            }
                            callback(failure)
                        }) { "Main teardown was rejected" }
                    }
                    if (mainFailure != null) throw AssertionError("Main teardown failed", mainFailure)
                }
            )
        } finally {
            try {
                handlers.backgroundLooper.quit()
                handlers.networkLooper.quit()
                handlers.coreLooper.quit()
            } finally {
                tearDownEmarsysComponent()
                FeatureTestUtils.resetFeatures()
            }
        }
    }

    fun <T> runOnUiThread(lambda: () -> T): T {
        var result: T? = null
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            result = lambda.invoke()
            latch.countDown()
        }
        latch.await()
        return result!!
    }

    fun retry(times: Int = 20, timeout: Long = 1000, action: () -> Unit) {
        try {
            action.invoke()
        } catch (e: Throwable) {
            if (times > 0) {
                retry(times - 1, timeout) {
                    Thread.sleep(timeout)
                    action.invoke()
                }
            } else {
                throw e
            }
        }
    }
}
