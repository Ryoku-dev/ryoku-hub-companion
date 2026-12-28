package dev.ryoku.hub.link

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val ivBytes = 12
private const val tagBits = 128

// One sealing style for every private file the app keeps, so a record is read the same way wherever
// it lives. A test hands in a plain key, so no keystore is needed.
internal class GcmVault(private val key: SecretKey) {
    fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        return cipher.iv + cipher.doFinal(plain)
    }

    fun open(sealed: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(tagBits, sealed, 0, ivBytes))
        return cipher.doFinal(sealed, ivBytes, sealed.size - ivBytes)
    }
}

// The phone's own key, made on first use and never readable by another app.
internal fun keystoreKey(alias: String): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }
}

// A software key, so the many small files are sealed fast while the keystore key only ever seals
// this one.
internal fun newDataKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

// Bytes the phone must not lose: written beside the file, synced, then renamed over it. A rename
// that fails leaves the old file exactly where it was, so a full disk or a torn write cannot eat
// what is already saved.
internal fun writeBytes(file: File, bytes: ByteArray): Boolean {
    val dir = file.parentFile ?: return false
    val temp = File(dir, "${file.name}.tmp")
    return try {
        // Asked in this order: another first write may make the folder between a look and a mkdirs.
        if (!dir.mkdirs() && !dir.isDirectory) return false
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        val moved = temp.renameTo(file)
        if (!moved) temp.delete()
        moved
    } catch (error: IOException) {
        temp.delete()
        false
    } catch (error: SecurityException) {
        temp.delete()
        false
    }
}
