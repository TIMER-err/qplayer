package dev.t1m3.qplayer.android.kmp

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.t1m3.qplayer.store.CredentialKeyProtector
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps QPlayer's data key with a non-exportable Android Keystore AES-GCM key.
 * Envelope: one nonce-length byte, the nonce, then ciphertext with its tag.
 */
class AndroidKeystoreKeyProtector : CredentialKeyProtector {

    override fun id(): String = "android-keystore"

    override fun protect(key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, loadOrCreateKey())
        val nonce = cipher.iv
        val ciphertext = cipher.doFinal(key)
        if (nonce == null || nonce.isEmpty() || nonce.size > 255) {
            throw GeneralSecurityException("Android Keystore returned an invalid nonce")
        }
        return byteArrayOf(nonce.size.toByte()) + nonce + ciphertext
    }

    override fun unprotect(protectedKey: ByteArray): ByteArray {
        if (protectedKey.size < 1 + 12 + 16) throw IOException("Android Keystore key envelope is truncated")
        val nonceLength = protectedKey[0].toInt() and 0xff
        if (nonceLength == 0 || protectedKey.size < 1 + nonceLength + 16) {
            throw IOException("Android Keystore key envelope is invalid")
        }
        val nonce = protectedKey.copyOfRange(1, 1 + nonceLength)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, loadExistingKey(), GCMParameterSpec(TAG_BITS, nonce))
        return cipher.doFinal(protectedKey, 1 + nonceLength, protectedKey.size - 1 - nonceLength)
    }

    private fun loadOrCreateKey(): SecretKey {
        (loadStore().getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun loadExistingKey(): SecretKey =
        loadStore().getKey(ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("Android Keystore credential key is missing")

    private fun loadStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "dev.t1m3.qplayer.credentials.master.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
