package com.emarsys.mobileengage.service

import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import com.emarsys.core.util.AndroidVersionUtils.isBelowUpsideDownCake
import com.emarsys.core.util.AndroidVersionUtils.isUpsideDownCake
import com.emarsys.core.util.AndroidVersionUtils.isVanillaIceCreamOrHigher
import com.emarsys.mobileengage.di.setupMobileEngageComponent
import com.emarsys.mobileengage.fake.FakeMobileEngageDependencyContainer
import com.emarsys.mobileengage.service.IntentUtils.createLaunchPendingIntent
import com.emarsys.mobileengage.service.IntentUtils.createNotificationHandlerServiceIntent
import com.emarsys.testUtil.InstrumentationRegistry.Companion.getTargetContext
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito

class IntentUtilsTest {

    private companion object {
        const val BACKGROUND_ACTIVITY_CREATOR_START_MODE_KEY =
            "android.activity.pendingIntentCreatorBackgroundActivityStartMode"
        const val BACKGROUND_ACTIVITY_START_MODE_KEY =
            "android.pendingIntent.backgroundActivityAllowed"

        const val TITLE = "title"
        const val BODY = "body"
        const val CHANNEL_ID = "channelId"
        const val COLLAPSE_ID = "testCollapseId"
        const val MULTICHANNEL_ID = "test multiChannel id"
        const val SID = "test sid"
        const val SMALL_RESOURCE_ID = 123
        const val COLOR_RESOURCE_ID = 456

        val notificationData = NotificationData(
            null,
            null,
            null,
            TITLE,
            BODY,
            CHANNEL_ID,
            campaignId = MULTICHANNEL_ID,
            sid = SID,
            smallIconResourceId = SMALL_RESOURCE_ID,
            colorResourceId = COLOR_RESOURCE_ID,
            collapseId = COLLAPSE_ID,
            operation = NotificationOperation.INIT.name,
            actions = null,
            inapp = null,
            u = "{\"customField\":\"customValue\"}",
            message_id = "messageId"
        )
    }

    private lateinit var context: Context
    private lateinit var mockContext: Context
    private lateinit var launchIntentForPackage: Intent
    private lateinit var mockPackageManager: PackageManager

    private val bundleCaptor = slot<Bundle>()
    private val intentCaptor = slot<Intent>()

    @Before
    fun init() {
        setupMobileEngageComponent(FakeMobileEngageDependencyContainer())

        context = getTargetContext()

        mockkStatic(PendingIntent::class)

        launchIntentForPackage = Intent()

        mockPackageManager = Mockito.mock(PackageManager::class.java)
        Mockito.`when`(
            mockPackageManager.getLaunchIntentForPackage(Mockito.anyString())
        ).thenReturn(launchIntentForPackage)

        mockContext = Mockito.mock(Context::class.java)

        Mockito.`when`(mockContext.packageManager)
            .thenReturn(mockPackageManager)

        Mockito.`when`(mockContext.packageName)
            .thenReturn("com.emarsys.mobileengage.test")

        every {
            PendingIntent.getActivity(
                mockContext,
                0,
                launchIntentForPackage,
                any(),
                any()
            )
        } returns mockk()
    }

    @After
    fun tearDown() {
        unmockkStatic(PendingIntent::class)
        bundleCaptor.clear()
        intentCaptor.clear()
    }

    @Test
    fun testCreateLaunchIntent() {
        if (isBelowUpsideDownCake) {
            val remoteIntent = Intent()
            val expectedExtras = Bundle()
            expectedExtras.putString("key", "value")
            remoteIntent.putExtras(expectedExtras)

            createLaunchPendingIntent(remoteIntent, mockContext)

            verify {
                PendingIntent.getActivity(
                    mockContext,
                    0,
                    capture(intentCaptor),
                    FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
                    null
                )
            }

            intentCaptor.captured.extras?.getString("key") shouldBe "value"
        }
    }

    @Test
    fun testCreateLaunchIntent_shouldCreatePendingIntentWithApplicationOptionsAboveApiLevel34() {
        if (isVanillaIceCreamOrHigher) {
            val remoteIntent = Intent()
            val expectedExtras = Bundle()
            expectedExtras.putString("key", "value")
            remoteIntent.putExtras(expectedExtras)

            createLaunchPendingIntent(remoteIntent, mockContext)

            verify {
                PendingIntent.getActivity(
                    mockContext,
                    0,
                    capture(intentCaptor),
                    FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
                    capture(bundleCaptor)
                )
            }

            bundleCaptor.captured.getInt(
                BACKGROUND_ACTIVITY_CREATOR_START_MODE_KEY
            ) shouldBe 1

            intentCaptor.captured.extras?.getString("key") shouldBe "value"
        }
    }

    @Test
    fun testCreateLaunchIntent_shouldCreatePendingIntentWithApplicationOptionsOnLevel34() {
        if (isUpsideDownCake) {
            val remoteIntent = Intent()
            val expectedExtras = Bundle()
            expectedExtras.putString("key", "value")
            remoteIntent.putExtras(expectedExtras)

            createLaunchPendingIntent(remoteIntent, mockContext)

            verify {
                PendingIntent.getActivity(
                    mockContext,
                    0,
                    capture(intentCaptor),
                    FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
                    capture(bundleCaptor)
                )
            }

            bundleCaptor.captured.getBoolean(
                BACKGROUND_ACTIVITY_START_MODE_KEY
            ) shouldBe true

            intentCaptor.captured.extras?.getString("key") shouldBe "value"
        }
    }

    @Test
    fun testCreateLaunchIntent_withNoBundleInIntent() {
        if (isBelowUpsideDownCake) {
            createLaunchPendingIntent(Intent(), mockContext)

            launchIntentForPackage.extras shouldBe null

            verify {
                PendingIntent.getActivity(
                    mockContext,
                    0,
                    capture(intentCaptor),
                    FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
                    null
                )
            }

            intentCaptor.captured.extras shouldBe null
        }
    }

    @Test
    fun testCreateLaunchIntent_withNoBundleInIntent_aboveApiLevel34() {
        if (isVanillaIceCreamOrHigher) {
            createLaunchPendingIntent(Intent(), mockContext)

            launchIntentForPackage.extras shouldBe null

            verify {
                PendingIntent.getActivity(
                    mockContext,
                    0,
                    capture(intentCaptor),
                    FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
                    capture(bundleCaptor)
                )
            }

            bundleCaptor.captured.getInt(
                BACKGROUND_ACTIVITY_CREATOR_START_MODE_KEY
            ) shouldBe 1

            intentCaptor.captured.extras shouldBe null
        }
    }

    @Test
    fun testCreateLaunchIntent_withNoBundleInIntent_onApiLevel34() {
        if (isUpsideDownCake) {
            createLaunchPendingIntent(Intent(), mockContext)

            launchIntentForPackage.extras shouldBe null

            verify {
                PendingIntent.getActivity(
                    mockContext,
                    0,
                    capture(intentCaptor),
                    FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
                    capture(bundleCaptor)
                )
            }

            bundleCaptor.captured.getBoolean(
                BACKGROUND_ACTIVITY_START_MODE_KEY
            ) shouldBe true

            intentCaptor.captured.extras shouldBe null
        }
    }

    @Test
    fun testCreateLaunchIntent_whenLaunchIntentForPackageIsNull() {
        Mockito.`when`(
            mockPackageManager.getLaunchIntentForPackage(Mockito.anyString())
        ).thenReturn(null)

        val result = createLaunchPendingIntent(Intent(), mockContext)

        result shouldBe null
    }

    @Test
    fun testCreateNotificationHandlerServiceIntent() {
        val resultIntent = createNotificationHandlerServiceIntent(
            context,
            notificationData,
            "action"
        )

        resultIntent.action shouldBe "action"

        val payload = resultIntent.getParcelableExtra<NotificationData>("payload")

        payload shouldBe notificationData
    }

    @Test
    fun createNotificationHandlerServiceIntent_withoutAction() {
        val resultIntent = createNotificationHandlerServiceIntent(
            context,
            notificationData,
            null
        )

        resultIntent.action shouldBe null
    }
}