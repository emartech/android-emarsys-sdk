package com.emarsys.core.storage

import android.content.Context
import android.content.SharedPreferences
import com.emarsys.core.crypto.SharedPreferenceCrypto

class SharedPreferencesV3Provider(
    context: Context,
    fileName: String,
    crypto: SharedPreferenceCrypto
) {
    private val storedPreferences =
        context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    private val sharedPreferences: SharedPreferences =
        EmarsysEncryptedSharedPreferencesV3(context, fileName, crypto)

    init {
        if (crypto.keyRecoveryRequired && removeEncryptedData()) {
            crypto.recoverKey()
        }
    }

    fun provide(): SharedPreferences = sharedPreferences

    private fun removeEncryptedData(): Boolean {
        val editor = storedPreferences.edit()
        storedPreferences.all.forEach { (key, value) ->
            if (value is String || value is Set<*>) {
                editor.remove(key)
            }
        }
        return editor.commit()
    }
}
