package com.emarsys.core.storage

import android.content.Context
import android.content.SharedPreferences
import com.emarsys.core.crypto.SharedPreferenceCrypto
import com.emarsys.core.di.tearDownCoreComponent
import com.emarsys.testUtil.ReflectionTestUtils
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test

class SharedPreferencesV3ProviderTest {

    private lateinit var mockContext: Context
    private lateinit var mockCrypto: SharedPreferenceCrypto
    private lateinit var mockEmarsysEncryptedSharedPreferencesV3: EmarsysEncryptedSharedPreferencesV3
    private lateinit var mockRealSharedPreferences: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setup() {
        mockContext = mockk()
        mockCrypto = mockk()
        mockEmarsysEncryptedSharedPreferencesV3 = mockk(relaxed = true)
        mockRealSharedPreferences = mockk()
        mockEditor = mockk()
        every { mockContext.getSharedPreferences(any(), any()) } returns mockRealSharedPreferences
        every { mockRealSharedPreferences.edit() } returns mockEditor
        every { mockCrypto.keyRecoveryRequired } returns false
    }

    @After
    fun tearDown() {
        tearDownCoreComponent()
    }

    @Test
    fun init_shouldRemoveOnlyEncryptedData_beforeRecoveringCryptoKey() {
        every { mockCrypto.keyRecoveryRequired } returns true
        every { mockCrypto.recoverKey() } just Runs
        every { mockRealSharedPreferences.all } returns mapOf(
            "string" to "encryptedValue",
            "stringSet" to setOf("encryptedValue"),
            "boolean" to true,
            "integer" to 1
        )
        every { mockEditor.remove(any()) } returns mockEditor
        every { mockEditor.commit() } returns true

        SharedPreferencesV3Provider(mockContext, "test_file", mockCrypto)

        verify { mockEditor.remove("string") }
        verify { mockEditor.remove("stringSet") }
        verify(exactly = 0) { mockEditor.remove("boolean") }
        verify(exactly = 0) { mockEditor.remove("integer") }
        verify { mockEditor.commit() }
        verify { mockCrypto.recoverKey() }
    }

    @Test
    fun init_shouldNotRecoverCryptoKey_whenEncryptedDataRemovalFails() {
        every { mockCrypto.keyRecoveryRequired } returns true
        every { mockRealSharedPreferences.all } returns mapOf(
            "string" to "encryptedValue"
        )
        every { mockEditor.remove(any()) } returns mockEditor
        every { mockEditor.commit() } returns false

        SharedPreferencesV3Provider(mockContext, "test_file", mockCrypto)

        verify(exactly = 0) { mockCrypto.recoverKey() }
    }

    @Test
    fun init_shouldKeepStoredData_whenCryptoKeyDoesNotNeedRecovery() {
        SharedPreferencesV3Provider(mockContext, "test_file", mockCrypto)

        verify(exactly = 0) { mockEditor.remove(any()) }
    }

    @Test
    fun testProvide() {
        val provider = SharedPreferencesV3Provider(mockContext, "test_file", mockCrypto)
        ReflectionTestUtils.setInstanceField(
            provider,
            "sharedPreferences",
            mockEmarsysEncryptedSharedPreferencesV3
        )

        provider.provide() shouldBe mockEmarsysEncryptedSharedPreferencesV3
    }
}
