package com.hadramout.mobile.core.router

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Immutable encrypted versions, isolated by endpoint and path. No automatic pruning.
 * Files are private to this installation; uninstall/key loss makes them unrecoverable. */
internal class EncryptedPortalBackups(context: Context) {
    private val root = File(context.applicationContext.noBackupFilesDir,"portal-backups-v1")
    fun scoped(endpoint: RouterEndpoint): PortalBackups = object: PortalBackups {
        private fun directory(path: String): File {
            val hash = MessageDigest.getInstance("SHA-256").digest((endpoint.binding()+"\n"+path).toByteArray(Charsets.UTF_8))
            return File(root,hash.joinToString("") { "%02x".format(it.toInt() and 255) })
        }
        private fun aad(path: String,id: String) = ("portal-v1\n"+endpoint.binding()+"\n"+path+"\n"+id).toByteArray(Charsets.UTF_8)
        override fun save(path: String, contents: String): String? = synchronized(lock) {
            try {
                if (!AuxiliaryValidation.text(contents,PortalText.MODERN_LIMIT)) return@synchronized null
                val dir = directory(path)
                if (!dir.isDirectory && !dir.mkdirs()) return@synchronized null
                if ((dir.listFiles()?.size ?: 256) >= 256) return@synchronized null
                val id=UUID.randomUUID().toString()
                val key=key(true) ?: return@synchronized null
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE,key)
                cipher.updateAAD(aad(path,id))
                if (cipher.iv.size!=12) return@synchronized null
                val plain=contents.toByteArray(Charsets.UTF_8)
                val bytes=try { byteArrayOf(1)+cipher.iv+cipher.doFinal(plain) } finally { plain.fill(0) }
                val file=AtomicFile(File(dir,id))
                val out=file.startWrite()
                try { out.write(bytes);out.fd.sync();file.finishWrite(out) } catch(e: Exception) { file.failWrite(out);throw e }
                if (load(path,id)==contents) id else null
            } catch (_: Exception) { null }
        }
        override fun load(path: String,id: String): String? = synchronized(lock) {
            try {
                if (!AuxiliaryValidation.backupId(id)) return@synchronized null
                val file=File(directory(path),id)
                if (!file.isFile || file.length() !in (PortalText.ENVELOPE_OVERHEAD+1)..(PortalText.MODERN_LIMIT+PortalText.ENVELOPE_OVERHEAD)) return@synchronized null
                val key=key(false) ?: return@synchronized null
                val bytes=AtomicFile(file).readFully()
                if(bytes.size !in (PortalText.ENVELOPE_OVERHEAD+1)..(PortalText.MODERN_LIMIT+PortalText.ENVELOPE_OVERHEAD) || bytes[0]!=1.toByte()) return@synchronized null
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes.copyOfRange(1,13)))
                cipher.updateAAD(aad(path,id))
                val plain=cipher.doFinal(bytes,13,bytes.size-13)
                try { PortalText.decode(plain,PortalText.MODERN_LIMIT) } finally { plain.fill(0) }
            } catch (_: Exception) { null }
        }
        override fun list(path: String): List<String> = synchronized(lock) {
            directory(path).listFiles()?.filter { it.isFile && AuxiliaryValidation.backupId(it.name) }
                ?.sortedByDescending { it.lastModified() }?.map { it.name }.orEmpty()
        }
    }
    private fun key(create: Boolean): SecretKey? {
        val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if(store.containsAlias(ALIAS)) return store.getKey(ALIAS,null) as? SecretKey
        // Never silently replace a lost key when encrypted backups exist.
        if(!create || root.walkTopDown().any { it.isFile }) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
            generateKey()
        }
    }
    companion object { private const val ALIAS="hadramout.portal.backups.v1";private val lock=Any() }
}
