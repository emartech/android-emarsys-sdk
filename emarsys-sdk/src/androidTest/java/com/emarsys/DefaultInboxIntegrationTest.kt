package com.emarsys


import android.app.Application
import com.emarsys.config.EmarsysConfig
import com.emarsys.core.api.result.Try
import com.emarsys.core.device.DeviceInfo
import com.emarsys.core.device.LanguageProvider
import com.emarsys.core.notification.NotificationManagerHelper
import com.emarsys.core.provider.clientid.ClientIdProvider
import com.emarsys.core.provider.version.VersionProvider
import com.emarsys.di.DefaultEmarsysComponent
import com.emarsys.di.DefaultEmarsysDependencies
import com.emarsys.mobileengage.api.inbox.InboxResult
import com.emarsys.testUtil.DatabaseTestUtils
import com.emarsys.testUtil.InstrumentationRegistry
import com.emarsys.testUtil.IntegrationTestUtils
import com.emarsys.testUtil.rules.ConnectionRule
import com.emarsys.testUtil.rules.DuplicatedThreadRule
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DefaultInboxIntegrationTest {
    @Rule
    @JvmField
    val duplicateThreadRule = DuplicatedThreadRule("CoreSDKHandlerThread")

    @Rule
    @JvmField
    val connectionRule = ConnectionRule(application)

    companion object {
        private const val APP_ID = "14C19-A121F"
        private const val SDK_VERSION = "2.1.0-integration"
        private const val LANGUAGE = "en-US"
        private const val MESSAGE_ID = Integer.MAX_VALUE.toString()
    }

    private lateinit var baseConfig: EmarsysConfig

    private val application: Application
        get() = InstrumentationRegistry.getTargetContext().applicationContext as Application


    @Before
    fun setup() {
        DatabaseTestUtils.deleteCoreDatabaseExceptClientId()

        baseConfig = EmarsysConfig.Builder()
            .application(application)
            .applicationCode(APP_ID)
            .build()

        val deviceInfo = DeviceInfo(
            application,
            mockk<ClientIdProvider>(relaxed = true).apply {
                every { provideClientId() } returns "inboxv1_integration_hwid"
            },
            mockk<VersionProvider>(relaxed = true).apply {
                every { provideSdkVersion() } returns SDK_VERSION
            },
            mockk<LanguageProvider>(relaxed = true).apply {
                every { provideLanguage(any()) } returns LANGUAGE
            },
            mockk<NotificationManagerHelper>(relaxed = true),
            isAutomaticPushSendingEnabled = true,
            isGooglePlayAvailable = true
        )

        DefaultEmarsysDependencies(baseConfig, object : DefaultEmarsysComponent(baseConfig) {
            override val deviceInfo: DeviceInfo
                get() = deviceInfo
        })

        Emarsys.setup(baseConfig)

        IntegrationTestUtils.doLogin(2575)
    }

    @After
    fun tearDown() {
        IntegrationTestUtils.tearDownEmarsys(application)
    }

    @Test
    fun testFetchInboxMessages() {
        val result = IntegrationTestUtils.awaitResult<Try<InboxResult>>("Fetch inbox messages") { callback ->
            Emarsys.messageInbox.fetchMessages { callback(it) }
        }
        result.errorCause shouldBe null
        result.result shouldNotBe null
    }

    @Test
    fun testAddTag() {
        val error = IntegrationTestUtils.awaitResult<Throwable?>("Add inbox tag") { callback ->
            Emarsys.messageInbox.addTag("TEST_TAG", MESSAGE_ID) { callback(it) }
        }
        error shouldBe null
    }

    @Test
    fun testRemoveTag() {
        val error = IntegrationTestUtils.awaitResult<Throwable?>("Remove inbox tag") { callback ->
            Emarsys.messageInbox.removeTag("TEST_TAG", MESSAGE_ID) { callback(it) }
        }
        error shouldBe null
    }
}
