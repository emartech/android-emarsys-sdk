package com.emarsys.core.crypto

import android.security.keystore.KeyProperties
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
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
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

class SharedPreferenceCryptoTest {
    private lateinit var keyStore: KeyStore

    @Before
    fun setup() {
        keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        keyStore.deleteEntry("emarsys_sdk_key_shared_pref_key_v3")
    }

    @After
    fun tearDown() {
        unmockkAll()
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
    fun recoverKey_shouldReplaceUnrecoverableKey_andEnableEncryption() {
        mockkStatic(KeyStore::class)
        mockkStatic(KeyGenerator::class)
        val mockedKeyStore = mockk<KeyStore>(relaxUnitFun = true)
        val mockedKeyGenerator = mockk<KeyGenerator>(relaxed = true)
        every { KeyStore.getInstance("AndroidKeyStore") } returns mockedKeyStore
        every { mockedKeyStore.containsAlias("emarsys_sdk_key_shared_pref_key_v3") } returns true
        every {
            mockedKeyStore.getKey(
                "emarsys_sdk_key_shared_pref_key_v3",
                null
            )
        } throws UnrecoverableKeyException()
        every {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES)
        } returns mockedKeyGenerator
        every { mockedKeyGenerator.generateKey() } returns SecretKeySpec(ByteArray(32), "AES")

        val crypto = SharedPreferenceCrypto()

        verify(exactly = 0) {
            mockedKeyStore.deleteEntry("emarsys_sdk_key_shared_pref_key_v3")
        }
        crypto.keyRecoveryRequired shouldBe true

        crypto.recoverKey()
        val encrypted = crypto.encrypt("testValue")

        verify(exactly = 1) {
            mockedKeyStore.deleteEntry("emarsys_sdk_key_shared_pref_key_v3")
        }
        crypto.keyRecoveryRequired shouldBe false
        crypto.decrypt(encrypted) shouldBe "testValue"
    }

    @Test
    fun recoverKey_shouldRemainPending_whenUnrecoverableKeyCannotBeDeleted() {
        mockkStatic(KeyStore::class)
        val mockedKeyStore = mockk<KeyStore>(relaxUnitFun = true)
        every { KeyStore.getInstance("AndroidKeyStore") } returns mockedKeyStore
        every { mockedKeyStore.containsAlias("emarsys_sdk_key_shared_pref_key_v3") } returns true
        every {
            mockedKeyStore.getKey(
                "emarsys_sdk_key_shared_pref_key_v3",
                null
            )
        } throws UnrecoverableKeyException()
        every {
            mockedKeyStore.deleteEntry("emarsys_sdk_key_shared_pref_key_v3")
        } throws KeyStoreException()

        val crypto = SharedPreferenceCrypto()

        crypto.recoverKey()

        crypto.keyRecoveryRequired shouldBe true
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
}