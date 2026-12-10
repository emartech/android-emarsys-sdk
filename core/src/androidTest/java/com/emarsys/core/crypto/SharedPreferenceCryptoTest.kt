package com.emarsys.core.crypto

import android.security.keystore.KeyProperties
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.di.CoreComponent
import com.emarsys.core.di.setupCoreComponent
import com.emarsys.core.di.tearDownCoreComponent
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.handler.SdkHandler
import com.emarsys.core.util.log.LogLevel
import com.emarsys.core.util.log.Logger
import com.emarsys.core.util.log.entry.LogEntry
import com.emarsys.core.util.log.entry.StatusLog
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator

class SharedPreferenceCryptoTest {
    private lateinit var keyStore: KeyStore

    @Before
    fun setup() {
        tearDownCoreComponent()
        keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        keyStore.deleteEntry("emarsys_sdk_key_shared_pref_key_v3")
    }

    @After
    fun tearDown() {
        unmockkAll()
        tearDownCoreComponent()
    }

    @Test
    fun init_shouldGenerateKey_ifNotPresent_inKeyStore() {
        mockkStatic(KeyGenerator::class)

        SharedPreferenceCrypto()

        verify { KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES) }
    }

    @Test
    fun init_shouldNotGenerateKey_ifPresent_inKeyStore() {
        mockkStatic(KeyGenerator::class)

        SharedPreferenceCrypto()
        SharedPreferenceCrypto()

        verify(exactly = 1) { KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES) }
    }

    @Test
    fun encrypt_decrypt_shouldWork() {
        val testValue = "testValue"

        val testCrypto = SharedPreferenceCrypto()
        val encrypted = testCrypto.encrypt(testValue)

        testCrypto.decrypt(encrypted) shouldBe testValue
    }

    @Test
    fun encrypt_shouldGenerateNewSecretKey_andRetryEncrypting_once_andReturnEncryptedValue_ifSucceeds() {
        val testValue = "testValue"
        mockkStatic(KeyGenerator::class)
        mockkStatic(Cipher::class)
        every { Cipher.getInstance("AES/GCM/NoPadding") } throws GeneralSecurityException("Test exception") andThenAnswer { callOriginal() }

        val testCrypto = SharedPreferenceCrypto()

        val result = testCrypto.encrypt(testValue)

        verify(exactly = 2) { KeyGenerator.getInstance(any()) }

        result shouldNotBe testValue
    }

    @Test
    fun encrypt_shouldGenerateNewSecretKey_andRetryEncrypting_once_andReturnInitialValue_ifFails() {
        val testValue = "testValue"
        mockkStatic(KeyGenerator::class)
        mockkStatic(Cipher::class)
        every { Cipher.getInstance("AES/GCM/NoPadding") } throws GeneralSecurityException("Test exception")

        val testCrypto = SharedPreferenceCrypto()

        val result = testCrypto.encrypt(testValue)

        verify(exactly = 2) { KeyGenerator.getInstance(any()) }
        result shouldBe testValue
    }

    @Test
    fun decrypt_shouldReturn_null_andGenerateNewSecretKey_ifGeneralSecurityExceptionHappens() {
        val testValue = "dGVzdFZhbHVlU2hvdWxkQmVTaXh0ZWVuQ2hhcnNMb25n"
        mockkStatic(KeyGenerator::class)
        mockkStatic(Cipher::class)
        every { Cipher.getInstance("AES/GCM/NoPadding") } throws GeneralSecurityException("Test exception")

        val testCrypto = SharedPreferenceCrypto()

        testCrypto.decrypt(testValue) shouldBe null

        verify { KeyGenerator.getInstance(any()) }
    }

    @Test
    fun decrypt_shouldReturn_encryptedValue_ifIllegalArgumentException_withBase64ErrorHappens() {
        val testValue = "testValueShouldBeSixteenCharsLong"

        val testCrypto = SharedPreferenceCrypto()
        testCrypto.decrypt(testValue) shouldBe testValue
    }

    @Test
    fun decrypt_shouldReturn_null_ifIllegalArgumentExceptionHappens() {
        val testValue = "dGVzdFZhbHVlU2hvdWxkQmVTaXh0ZWVuQ2hhcnNMb25n"
        mockkStatic(Cipher::class)
        every { Cipher.getInstance("AES/GCM/NoPadding") } throws IllegalArgumentException("Test exception")

        val testCrypto = SharedPreferenceCrypto()
        testCrypto.decrypt(testValue) shouldBe null
    }

    @Test
    fun decrypt_shouldReturn_null_ifExceptionHappens() {
        val testValue = "testValue"

        val testCrypto = SharedPreferenceCrypto()
        testCrypto.decrypt(testValue) shouldBe null
    }

    @Test
    fun encrypt_shouldNotThrow_whenCreateSecretKey_throwsProviderException_duringRecovery() {
        val testValue = "testValue"
        val testCrypto = SharedPreferenceCrypto()
        mockkStatic(KeyGenerator::class)
        mockkStatic(Cipher::class)
        every { Cipher.getInstance("AES/GCM/NoPadding") } throws GeneralSecurityException("Keystore operation failed")
        every { KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES) } throws ProviderException("Keystore key generation failed")

        val result = testCrypto.encrypt(testValue)

        result shouldBe testValue
    }

    @Test
    fun decrypt_shouldNotThrow_whenCreateSecretKey_throwsProviderException_duringRecovery() {
        val testValue = "dGVzdFZhbHVlU2hvdWxkQmVTaXh0ZWVuQ2hhcnNMb25n"
        val testCrypto = SharedPreferenceCrypto()
        mockkStatic(KeyGenerator::class)
        mockkStatic(Cipher::class)
        every { Cipher.getInstance("AES/GCM/NoPadding") } throws GeneralSecurityException("Keystore operation failed")
        every { KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES) } throws ProviderException("Keystore key generation failed")

        val result = testCrypto.decrypt(testValue)

        result shouldBe null
    }

    @Test
    fun init_shouldNotThrow_whenKeyStore_load_throwsKeyStoreException() {
        mockkStatic(KeyStore::class)
        val mockKeyStore = mockk<KeyStore>(relaxed = true)
        every { KeyStore.getInstance("AndroidKeyStore") } returns mockKeyStore
        every { mockKeyStore.load(null) } throws java.security.KeyStoreException("Keystore unavailable")

        var thrownException: Exception? = null
        try {
            SharedPreferenceCrypto()
        } catch (e: Exception) {
            thrownException = e
        }

        thrownException shouldBe null
    }

    @Test
    fun init_shouldDeleteAliasAndCreateNewSecretKey_ifExistingIsNotRecoverable() {
        mockkStatic(KeyGenerator::class)

        val mockedKeyStore = mockk<KeyStore>(relaxUnitFun = true)
        every { mockedKeyStore.containsAlias("emarsys_sdk_key_shared_pref_key_v3") } returns true
        every { mockedKeyStore.getKey("emarsys_sdk_key_shared_pref_key_v3", null) } throws UnrecoverableKeyException()

        mockkStatic(KeyStore::class)
        every { KeyStore.getInstance("AndroidKeyStore") } returns mockedKeyStore

        val testCrypto = SharedPreferenceCrypto()

        verify { mockedKeyStore.deleteEntry("emarsys_sdk_key_shared_pref_key_v3") }
        verify { KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES) }

        val testValue = "testValue"
        testCrypto.decrypt(testCrypto.encrypt(testValue)) shouldBe testValue
    }

    @Test
    fun logCryptoError_shouldNotThrow_whenCoreComponentIsNotSetup() {
        mockkStatic(KeyStore::class)
        every { KeyStore.getInstance("AndroidKeyStore") } throws KeyStoreException("Keystore unavailable")

        val testCrypto = SharedPreferenceCrypto()

        testCrypto.encrypt("testValue") shouldBe "testValue"
        testCrypto.decrypt("testValue") shouldBe null
    }

    @Test
    fun logCryptoError_shouldPostLogToCoreHandler_insteadOfLoggingSynchronously() {
        val runnableSlot = slot<Runnable>()
        val mockCoreHandler = mockk<SdkHandler>()
        every { mockCoreHandler.post(capture(runnableSlot)) } returns true
        val mockHandlerHolder = mockk<ConcurrentHandlerHolder>()
        every { mockHandlerHolder.coreHandler } returns mockCoreHandler
        val mockLogger = mockk<Logger>(relaxed = true)
        val mockCoreComponent = mockk<CoreComponent>()
        every { mockCoreComponent.concurrentHandlerHolder } returns mockHandlerHolder
        every { mockCoreComponent.logger } returns mockLogger
        setupCoreComponent(mockCoreComponent)

        mockkStatic(KeyStore::class)
        every { KeyStore.getInstance("AndroidKeyStore") } throws KeyStoreException("Keystore unavailable")

        SharedPreferenceCrypto()

        verify(exactly = 1) { mockCoreHandler.post(any()) }
        verify(exactly = 0) { mockCoreComponent.logger }
        verify(exactly = 0) { mockLogger.handleLog(any(), any(), any()) }

        runnableSlot.captured.run()

        val logEntrySlot = slot<LogEntry>()
        verify(exactly = 1) { mockLogger.handleLog(LogLevel.DEBUG, capture(logEntrySlot), any()) }
        val logEntry = logEntrySlot.captured
        logEntry.shouldBeInstanceOf<StatusLog>()
        logEntry.data["className"] shouldBe "SharedPreferenceCrypto"
        logEntry.data["methodName"] shouldBe "getOrCreateSecretKey"
        logEntry.data["parameters"] shouldBe mapOf(
            "reason" to "Failed to decrypt value: init",
            "exception" to "Keystore unavailable"
        )
    }

    @Test
    fun logCryptoError_shouldNotRecursivelyCreateSharedPreferenceCrypto_whenLoggerInitializationCreatesCrypto() {
        val concurrentHandlerHolder = ConcurrentHandlerHolderFactory.create()
        val mockLogger = mockk<Logger>(relaxed = true)
        val cryptoCreationsDuringLoggerInit = AtomicInteger(0)
        val testThread = Thread.currentThread()
        val loggerAccessedOnCallerThread = AtomicInteger(0)

        val lazyLogger by lazy {
            cryptoCreationsDuringLoggerInit.incrementAndGet()
            SharedPreferenceCrypto()
            mockLogger
        }
        val mockCoreComponent = mockk<CoreComponent>()
        every { mockCoreComponent.concurrentHandlerHolder } returns concurrentHandlerHolder
        every { mockCoreComponent.logger } answers {
            if (Thread.currentThread() == testThread) {
                loggerAccessedOnCallerThread.incrementAndGet()
            }
            lazyLogger
        }
        setupCoreComponent(mockCoreComponent)

        mockkStatic(KeyStore::class)
        every { KeyStore.getInstance("AndroidKeyStore") } throws KeyStoreException("Keystore unavailable")

        try {
            SharedPreferenceCrypto()

            loggerAccessedOnCallerThread.get() shouldBe 0

            waitForCoreHandler(concurrentHandlerHolder)
            waitForCoreHandler(concurrentHandlerHolder)

            cryptoCreationsDuringLoggerInit.get() shouldBe 1
            verify(exactly = 2) { mockLogger.handleLog(LogLevel.DEBUG, any(), any()) }
        } finally {
            concurrentHandlerHolder.coreLooper.quit()
            concurrentHandlerHolder.networkLooper.quit()
            concurrentHandlerHolder.backgroundLooper.quit()
        }
    }

    private fun waitForCoreHandler(concurrentHandlerHolder: ConcurrentHandlerHolder) {
        val latch = CountDownLatch(1)
        concurrentHandlerHolder.coreHandler.post { latch.countDown() }
        latch.await(5, TimeUnit.SECONDS) shouldBe true
    }
}
